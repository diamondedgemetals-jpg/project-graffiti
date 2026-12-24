import * as assert from "node:assert/strict";
import { test } from "node:test";
import {
  ADMOB_PUBLISHER_ID,
  FIRESTORE_DATABASE_ID,
  MAX_REWARDED_CREDITS_PER_DAY,
  resolveSkuCatalogEntry,
} from "../src/catalog";
import {
  DocRefLike,
  DocSnapshotLike,
  DomainError,
  FirestoreLike,
  TransactionLike,
  admobSsvCallbackHandler,
  consumeSprayCanTokenHandler,
  recordRewardedAdTokenHandler,
  verifyPlayPurchaseHandler,
} from "../src/handlers";

class InMemoryFirestore implements FirestoreLike {
  readonly docs = new Map<string, Record<string, unknown>>();

  doc(path: string): DocRefLike {
    return { path };
  }

  async runTransaction<T>(fn: (tx: TransactionLike) => Promise<T>): Promise<T> {
    const staged = new Map(this.docs);
    const tx: TransactionLike = {
      async get(ref: DocRefLike): Promise<DocSnapshotLike> {
        const val = staged.get(ref.path);
        return {
          exists: val !== undefined,
          data: () => (val ? { ...val } : undefined),
        };
      },
      set(ref: DocRefLike, data: Record<string, unknown>) {
        staged.set(ref.path, { ...data });
      },
    };
    const result = await fn(tx);
    this.docs.clear();
    for (const [k, v] of staged.entries()) {
      this.docs.set(k, v);
    }
    return result;
  }
}

test("targets the exact named Firestore database ID", () => {
  assert.equal(
    FIRESTORE_DATABASE_ID,
    "ai-studio-android-projectg-4694c7ae-ae6b-4558-ad44-d8565b269ea9"
  );
  assert.ok(resolveSkuCatalogEntry("annual_street_king_499"));
  assert.ok(resolveSkuCatalogEntry("annual_all_city_legend_999"));
  assert.ok(resolveSkuCatalogEntry("lifetime_all_city_legend_2199"));
  assert.ok(resolveSkuCatalogEntry("credits_refill_50_299"));
  assert.ok(resolveSkuCatalogEntry("credits_refill_180_699"));
  assert.equal(resolveSkuCatalogEntry("bogus_sku"), null);
});

test("verifyPlayPurchaseHandler deduplicates tokens, grants spray cans, and flips access on spend", async () => {
  const db = new InMemoryFirestore();
  const verifier = {
    async verify() {
      return { valid: true, orderId: "GPA.1001" };
    },
  };

  const first = await verifyPlayPurchaseHandler(
    db,
    verifier,
    "user-1",
    { skuId: "credits_refill_50_299", purchaseToken: "tok-abc-123" },
    1000
  );
  assert.equal(first.alreadyProcessed, false);
  assert.equal(first.wallet.paidTopUpCredits, 50);
  assert.equal(first.wallet.aiCredits, 50);
  assert.equal(first.wallet.hasActivePaidAccess, true);
  assert.equal(first.wallet.isAdFree, true);

  // Replay of same token must be idempotent
  const replay = await verifyPlayPurchaseHandler(
    db,
    verifier,
    "user-1",
    { skuId: "credits_refill_50_299", purchaseToken: "tok-abc-123" },
    2000
  );
  assert.equal(replay.alreadyProcessed, true);
  assert.equal(replay.wallet.paidTopUpCredits, 50);
});

test("verifyPlayPurchaseHandler rejects suspended subscriptions", async () => {
  const db = new InMemoryFirestore();
  const verifier = {
    async verify() {
      return { valid: false, suspended: true, reason: "SUBSCRIPTION_STATE_PAUSED" };
    },
  };

  await assert.rejects(
    () =>
      verifyPlayPurchaseHandler(db, verifier, "user-1", {
        skuId: "annual_street_king_499",
        purchaseToken: "tok-sub-paused",
      }),
    (err: unknown) => err instanceof DomainError && err.code === "failed-precondition"
  );
});

test("recordRewardedAdTokenHandler enforces daily cap and separates freeTokens from paidTopUpCredits", async () => {
  const db = new InMemoryFirestore();
  const now = Date.UTC(2026, 11, 21, 12, 0, 0);

  for (let i = 1; i <= MAX_REWARDED_CREDITS_PER_DAY; i++) {
    const res = await recordRewardedAdTokenHandler(
      db,
      "user-2",
      {
        eventId: `evt-${i}`,
        adUnitId: "ca-app-pub-4285355284769713/test",
        publisherId: ADMOB_PUBLISHER_ID,
      },
      now + i
    );
    assert.equal(res.wallet.freeTokens, i);
    assert.equal(res.wallet.paidTopUpCredits, 0);
    assert.equal(res.wallet.hasActivePaidAccess, false);
    assert.equal(res.wallet.isAdFree, false);
  }

  await assert.rejects(
    () =>
      recordRewardedAdTokenHandler(
        db,
        "user-2",
        {
          eventId: "evt-4",
          adUnitId: "ca-app-pub-4285355284769713/test",
          publisherId: ADMOB_PUBLISHER_ID,
        },
        now + 4
      ),
    (err: unknown) => err instanceof DomainError && err.code === "failed-precondition"
  );
});

test("consumeSprayCanTokenHandler consumes freeTokens first, then paidTopUpCredits, re-locking paid access at 0", async () => {
  const db = new InMemoryFirestore();
  const verifier = { async verify() { return { valid: true }; } };

  // Seed 1 free token + 1 paid refill? Use smaller simulated refill via direct wallet? Use refill 50 + 1 free
  await verifyPlayPurchaseHandler(db, verifier, "user-3", {
    skuId: "credits_refill_50_299",
    purchaseToken: "tok-50",
  });
  await recordRewardedAdTokenHandler(db, "user-3", {
    eventId: "free-1",
    adUnitId: "ca-app-pub-4285355284769713/reward",
    publisherId: ADMOB_PUBLISHER_ID,
  });

  // First consume spends FREE_TOKEN
  const c1 = await consumeSprayCanTokenHandler(db, "user-3", { eventId: "c1" });
  assert.equal(c1.tokenKind, "FREE_TOKEN");
  assert.equal(c1.wallet.freeTokens, 0);
  assert.equal(c1.wallet.paidTopUpCredits, 50);

  // Spend all 50 SPRAY_CAN tokens
  let last = c1;
  for (let i = 1; i <= 50; i++) {
    last = await consumeSprayCanTokenHandler(db, "user-3", { eventId: `spend-${i}` });
  }
  assert.equal(last.wallet.paidTopUpCredits, 0);
  assert.equal(last.wallet.aiCredits, 0);
  assert.equal(last.wallet.hasActivePaidAccess, false);
  assert.equal(last.wallet.isAdFree, true); // ad-free persists after purchase

  // 51st consume must fail without going negative
  await assert.rejects(
    () => consumeSprayCanTokenHandler(db, "user-3", { eventId: "spend-51" }),
    (err: unknown) => err instanceof DomainError && err.code === "failed-precondition"
  );
});

test("admobSsvCallbackHandler rejects invalid signature and records valid SSV", async () => {
  const db = new InMemoryFirestore();
  const bad = await admobSsvCallbackHandler(
    db,
    { async verify() { return false; } },
    { user_id: "user-4", transaction_id: "tx-1", ad_unit: "unit-1" }
  );
  assert.equal(bad.ok, false);
  assert.equal(bad.status, 403);

  const good = await admobSsvCallbackHandler(
    db,
    { async verify() { return true; } },
    { user_id: "user-4", transaction_id: "tx-1", ad_unit: "unit-1" }
  );
  assert.equal(good.ok, true);
  assert.equal(good.status, 200);
});

test("index.ts loads without top-level parameter resolution and exports all 6 V2 triggers", async () => {
  const mod = await import("../src/index");
  assert.equal(typeof mod.verifyPlayPurchase, "function");
  assert.equal(typeof mod.recordRewardedAdToken, "function");
  assert.equal(typeof mod.consumeSprayCanToken, "function");
  assert.equal(typeof mod.admobSsvCallback, "function");
  assert.equal(typeof mod.onGraffitiCloudEvent, "function");
  assert.equal(typeof mod.onPlayRtdnEvent, "function");
});
