import * as assert from "node:assert/strict";
import { AddressInfo } from "node:net";
import { test } from "node:test";
import { ADMOB_PUBLISHER_ID } from "../src/catalog";
import { DocRefLike, DocSnapshotLike, FirestoreLike, TransactionLike } from "../src/handlers";
import { createAppServer } from "../src/server";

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

async function withServer(
  fn: (baseUrl: string) => Promise<void>
): Promise<void> {
  const db = new InMemoryFirestore();
  const server = createAppServer({
    isConfigured: () => true,
    getDb: () => db,
    verifyIdToken: async (token) => {
      if (token === "valid-token") return "uid-123";
      throw new Error("bad token");
    },
    playVerifier: {
      async verify() {
        return { valid: true, orderId: "GPA.TEST-1" };
      },
    },
    admobSsvVerifier: {
      async verify(q) {
        return q.signature === "good-sig";
      },
    },
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address() as AddressInfo;
  try {
    await fn(`http://127.0.0.1:${port}`);
  } finally {
    await new Promise<void>((resolve, reject) => server.close((err) => (err ? reject(err) : resolve())));
  }
}

test("GET /healthz returns 200 ok", async () => {
  await withServer(async (baseUrl) => {
    const res = await fetch(`${baseUrl}/healthz`);
    assert.equal(res.status, 200);
    const body = (await res.json()) as { ok: boolean; service: string; firestoreConfigured: boolean };
    assert.equal(body.ok, true);
    assert.equal(body.service, "project-graffiti-api");
    assert.equal(body.firestoreConfigured, true);
  });
});

test("POST /api/verify-play-purchase requires Bearer auth and credits wallet on valid token", async () => {
  await withServer(async (baseUrl) => {
    const unauth = await fetch(`${baseUrl}/api/verify-play-purchase`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ skuId: "credits_refill_50_299", purchaseToken: "tok-1" }),
    });
    assert.equal(unauth.status, 401);

    const ok = await fetch(`${baseUrl}/api/verify-play-purchase`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-token",
      },
      body: JSON.stringify({ skuId: "credits_refill_50_299", purchaseToken: "tok-1" }),
    });
    assert.equal(ok.status, 200);
    const data = (await ok.json()) as { alreadyProcessed: boolean; wallet: { paidTopUpCredits: number } };
    assert.equal(data.alreadyProcessed, false);
    assert.equal(data.wallet.paidTopUpCredits, 50);
  });
});

test("POST /api/record-rewarded-ad-token and /api/consume-spray-can-token work end-to-end", async () => {
  await withServer(async (baseUrl) => {
    const grant = await fetch(`${baseUrl}/api/record-rewarded-ad-token`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-token",
      },
      body: JSON.stringify({
        eventId: "reward-1",
        adUnitId: "ca-app-pub-4285355284769713/reward",
        publisherId: ADMOB_PUBLISHER_ID,
      }),
    });
    assert.equal(grant.status, 200);

    const consume = await fetch(`${baseUrl}/api/consume-spray-can-token`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-token",
      },
      body: JSON.stringify({ eventId: "consume-1" }),
    });
    assert.equal(consume.status, 200);
    const body = (await consume.json()) as { tokenKind: string; wallet: { freeTokens: number } };
    assert.equal(body.tokenKind, "FREE_TOKEN");
    assert.equal(body.wallet.freeTokens, 0);
  });
});

test("GET /api/admob-ssv validates signature and returns 403 or 200", async () => {
  await withServer(async (baseUrl) => {
    const bad = await fetch(`${baseUrl}/api/admob-ssv?user_id=u1&transaction_id=t1&ad_unit=a1&signature=bad`);
    assert.equal(bad.status, 403);

    const good = await fetch(`${baseUrl}/api/admob-ssv?user_id=u1&transaction_id=t1&ad_unit=a1&signature=good-sig`);
    assert.equal(good.status, 200);
  });
});

test("Pub/Sub status, events push, and Play RTDN push routes work end-to-end", async () => {
  await withServer(async (baseUrl) => {
    const statusRes = await fetch(`${baseUrl}/api/pubsub/status`);
    assert.equal(statusRes.status, 200);
    const statusBody = (await statusRes.json()) as { ok: boolean; cloudEventsTopic: string; playRtdnTopic: string };
    assert.equal(statusBody.ok, true);
    assert.equal(statusBody.cloudEventsTopic, "graffiti-cloud-events");
    assert.equal(statusBody.playRtdnTopic, "graffiti-play-rtdn");

    const eventData = Buffer.from(
      JSON.stringify({ eventType: "BLACKBOOK_SYNCED", uid: "uid-123", source: "android-app", timestamp: 1700000000 })
    ).toString("base64");
    const pushRes = await fetch(`${baseUrl}/api/pubsub/events`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        message: { data: eventData, messageId: "msg-test-1", attributes: { source: "android-app" } },
        subscription: "projects/project-graffiti-c3b6d/subscriptions/graffiti-cloud-events-render-sub",
      }),
    });
    assert.equal(pushRes.status, 200);

    const rtdnData = Buffer.from(
      JSON.stringify({
        packageName: "com.aistudio.graffiti.qpmkrz",
        testNotification: { version: "1.0" },
      })
    ).toString("base64");
    const rtdnRes = await fetch(`${baseUrl}/api/pubsub/play-rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        message: { data: rtdnData, messageId: "rtdn-test-1" },
      }),
    });
    assert.equal(rtdnRes.status, 200);
    const rtdnBody = (await rtdnRes.json()) as { ok: boolean; kind: string };
    assert.equal(rtdnBody.ok, true);
    assert.equal(rtdnBody.kind, "TEST");
  });
});
