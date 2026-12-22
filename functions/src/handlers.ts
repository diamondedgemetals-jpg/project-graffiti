import * as crypto from "node:crypto";
import {
  ADMOB_PUBLISHER_ID,
  ANDROID_PACKAGE_NAME,
  MAX_REWARDED_CREDITS_PER_DAY,
  resolveSkuCatalogEntry,
} from "./catalog";

export interface WalletDocument {
  uid: string;
  tier: string;
  freeTokens: number;
  paidTopUpCredits: number;
  aiCredits: number;
  isAdFree: boolean;
  hasActivePaidAccess: boolean;
  rewardedDay: string;
  rewardedCountToday: number;
  updatedAt: number;
}

export interface DocSnapshotLike {
  exists: boolean;
  data(): Record<string, unknown> | undefined;
}

export interface DocRefLike {
  path: string;
}

export interface TransactionLike {
  get(ref: DocRefLike): Promise<DocSnapshotLike>;
  set(ref: DocRefLike, data: Record<string, unknown>, options?: { merge?: boolean }): void;
}

export interface FirestoreLike {
  doc(path: string): DocRefLike;
  runTransaction<T>(fn: (tx: TransactionLike) => Promise<T>): Promise<T>;
}

export interface PlayVerificationOutcome {
  valid: boolean;
  suspended?: boolean;
  orderId?: string;
  reason?: string;
}

export interface PlayPurchaseVerifier {
  verify(params: {
    packageName: string;
    skuId: string;
    purchaseToken: string;
    productType: "subs" | "inapp";
  }): Promise<PlayVerificationOutcome>;
}

export interface AdMobSsvVerifier {
  verify(rawQuery: Record<string, string | undefined>): Promise<boolean>;
}

export class DomainError extends Error {
  constructor(
    public readonly code: "invalid-argument" | "permission-denied" | "failed-precondition" | "unauthenticated",
    message: string
  ) {
    super(message);
  }
}

export function sha256Hex(value: string): string {
  return crypto.createHash("sha256").update(value, "utf8").digest("hex");
}

export function utcDayKey(nowMs: number = Date.now()): string {
  const d = new Date(nowMs);
  const y = d.getUTCFullYear().toString().padStart(4, "0");
  const m = (d.getUTCMonth() + 1).toString().padStart(2, "0");
  const day = d.getUTCDate().toString().padStart(2, "0");
  return `${y}${m}${day}`;
}

export function defaultWallet(uid: string, nowMs: number = Date.now()): WalletDocument {
  return {
    uid,
    tier: "FREE",
    freeTokens: 0,
    paidTopUpCredits: 0,
    aiCredits: 0,
    isAdFree: false,
    hasActivePaidAccess: false,
    rewardedDay: utcDayKey(nowMs),
    rewardedCountToday: 0,
    updatedAt: nowMs,
  };
}

function normalizeWallet(uid: string, raw: Record<string, unknown> | undefined, nowMs: number): WalletDocument {
  if (!raw) return defaultWallet(uid, nowMs);
  const tier = typeof raw.tier === "string" && raw.tier.length > 0 ? raw.tier : "FREE";
  const freeTokens = typeof raw.freeTokens === "number" ? Math.max(0, Math.floor(raw.freeTokens)) : 0;
  const paidTopUpCredits =
    typeof raw.paidTopUpCredits === "number" ? Math.max(0, Math.floor(raw.paidTopUpCredits)) : 0;
  const aiCredits = typeof raw.aiCredits === "number" ? Math.max(0, Math.floor(raw.aiCredits)) : 0;
  const isPro = tier !== "FREE";
  const isAdFree = Boolean(raw.isAdFree) || isPro || paidTopUpCredits > 0;
  const hasActivePaidAccess = isPro || paidTopUpCredits > 0;
  const rewardedDay = typeof raw.rewardedDay === "string" ? raw.rewardedDay : utcDayKey(nowMs);
  const rewardedCountToday =
    typeof raw.rewardedCountToday === "number" ? Math.max(0, Math.floor(raw.rewardedCountToday)) : 0;
  return {
    uid,
    tier,
    freeTokens,
    paidTopUpCredits,
    aiCredits,
    isAdFree,
    hasActivePaidAccess,
    rewardedDay,
    rewardedCountToday,
    updatedAt: typeof raw.updatedAt === "number" ? raw.updatedAt : nowMs,
  };
}

function selectHigherTier(currentTier: string, nextTier: string): string {
  const rank: Record<string, number> = {
    FREE: 0,
    STREET_KING_ANNUAL: 1,
    PACKOUT_PRO: 2,
    STREET_KING_999: 3,
    ALL_CITY_LEGEND_ANNUAL: 4,
    ALL_CITY_LEGEND_1999: 5,
    PRO_PLUS: 6,
  };
  return (rank[nextTier] ?? 0) >= (rank[currentTier] ?? 0) ? nextTier : currentTier;
}

export interface HandlerConfig {
  androidPackageName?: string;
  admobPublisherId?: string;
  maxRewardedCreditsPerDay?: number;
}

export async function verifyPlayPurchaseHandler(
  db: FirestoreLike,
  verifier: PlayPurchaseVerifier,
  uid: string,
  input: {
    skuId?: string;
    purchaseToken?: string;
    packageName?: string;
    eventId?: string;
    appVersionCode?: number;
  },
  nowMs: number = Date.now(),
  config: HandlerConfig = {}
): Promise<{ alreadyProcessed: boolean; wallet: WalletDocument; eventId: string }> {
  const expectedPackageName = config.androidPackageName ?? ANDROID_PACKAGE_NAME;
  const expectedPublisherId = config.admobPublisherId ?? ADMOB_PUBLISHER_ID;
  if (!uid) throw new DomainError("unauthenticated", "Authentication required.");
  const skuId = (input.skuId ?? "").split(":")[0].trim();
  const catalogEntry = resolveSkuCatalogEntry(skuId);
  if (!catalogEntry) {
    throw new DomainError("invalid-argument", `Unknown SKU '${skuId}'.`);
  }
  const purchaseToken = (input.purchaseToken ?? "").trim();
  if (!purchaseToken) {
    throw new DomainError("invalid-argument", "purchaseToken is required.");
  }
  const packageName = (input.packageName ?? expectedPackageName).trim();
  if (packageName !== expectedPackageName) {
    throw new DomainError("permission-denied", "Invalid packageName.");
  }

  const verification = await verifier.verify({
    packageName,
    skuId: catalogEntry.skuId,
    purchaseToken,
    productType: catalogEntry.productType,
  });

  if (verification.suspended) {
    throw new DomainError("failed-precondition", "Subscription is suspended in Google Play.");
  }
  if (!verification.valid) {
    throw new DomainError("permission-denied", verification.reason ?? "Play purchase verification failed.");
  }

  const tokenHash = sha256Hex(purchaseToken);
  const eventId = (input.eventId ?? `play_${tokenHash.slice(0, 32)}`).trim();
  const purchaseRef = db.doc(`users/${uid}/purchases/${tokenHash}`);
  const walletRef = db.doc(`users/${uid}/wallet/state`);
  const eventRef = db.doc(`users/${uid}/token_events/${eventId}`);

  return db.runTransaction(async (tx) => {
    const existingPurchase = await tx.get(purchaseRef);
    const existingWalletSnap = await tx.get(walletRef);
    const currentWallet = normalizeWallet(uid, existingWalletSnap.data(), nowMs);

    if (existingPurchase.exists) {
      return { alreadyProcessed: true, wallet: currentWallet, eventId };
    }

    const nextTier = catalogEntry.isConsumable
      ? currentWallet.tier
      : selectHigherTier(currentWallet.tier, catalogEntry.tierName);
    const nextPaidTopUp = catalogEntry.isConsumable
      ? currentWallet.paidTopUpCredits + catalogEntry.creditsGranted
      : currentWallet.paidTopUpCredits;
    const nextAiCredits = currentWallet.aiCredits + catalogEntry.creditsGranted;
    const nextWallet: WalletDocument = {
      ...currentWallet,
      tier: nextTier,
      paidTopUpCredits: nextPaidTopUp,
      aiCredits: nextAiCredits,
      isAdFree: true,
      hasActivePaidAccess: nextTier !== "FREE" || nextPaidTopUp > 0,
      updatedAt: nowMs,
    };

    tx.set(purchaseRef, {
      purchaseTokenHash: tokenHash,
      uid,
      skuId: catalogEntry.skuId,
      productType: catalogEntry.productType,
      creditsGranted: catalogEntry.creditsGranted,
      orderId: verification.orderId ?? "",
      purchaseState: "PURCHASED",
      verifiedAt: nowMs,
    });
    tx.set(walletRef, nextWallet as unknown as Record<string, unknown>);
    tx.set(eventRef, {
      eventId,
      uid,
      eventType: catalogEntry.isConsumable ? "PURCHASE_SPRAY_CANS" : "SUBSCRIPTION_GRANT",
      tokenKind: "SPRAY_CAN",
      delta: catalogEntry.creditsGranted,
      source: "google_play",
      adUnitId: "",
      publisherId: expectedPublisherId,
      appVersionCode: typeof input.appVersionCode === "number" && input.appVersionCode > 0 ? input.appVersionCode : 1,
      platform: "android",
      createdAt: nowMs,
    });

    return { alreadyProcessed: false, wallet: nextWallet, eventId };
  });
}

export async function recordRewardedAdTokenHandler(
  db: FirestoreLike,
  uid: string,
  input: {
    eventId?: string;
    adUnitId?: string;
    publisherId?: string;
    appVersionCode?: number;
  },
  nowMs: number = Date.now(),
  config: HandlerConfig = {}
): Promise<{ alreadyProcessed: boolean; wallet: WalletDocument; eventId: string }> {
  const expectedPublisherId = config.admobPublisherId ?? ADMOB_PUBLISHER_ID;
  const maxPerDay = config.maxRewardedCreditsPerDay ?? MAX_REWARDED_CREDITS_PER_DAY;
  if (!uid) throw new DomainError("unauthenticated", "Authentication required.");
  const adUnitId = (input.adUnitId ?? "").trim();
  const publisherId = (input.publisherId ?? expectedPublisherId).trim();
  if (!adUnitId) {
    throw new DomainError("invalid-argument", "adUnitId is required.");
  }
  if (publisherId !== expectedPublisherId) {
    throw new DomainError("permission-denied", "Publisher ID mismatch.");
  }
  const eventId = (input.eventId ?? crypto.randomUUID()).trim();
  if (!eventId || eventId.length > 128) {
    throw new DomainError("invalid-argument", "Invalid eventId.");
  }

  const walletRef = db.doc(`users/${uid}/wallet/state`);
  const eventRef = db.doc(`users/${uid}/token_events/${eventId}`);
  const today = utcDayKey(nowMs);

  return db.runTransaction(async (tx) => {
    const existingEvent = await tx.get(eventRef);
    const walletSnap = await tx.get(walletRef);
    const currentWallet = normalizeWallet(uid, walletSnap.data(), nowMs);

    if (existingEvent.exists) {
      return { alreadyProcessed: true, wallet: currentWallet, eventId };
    }

    const usedToday = currentWallet.rewardedDay === today ? currentWallet.rewardedCountToday : 0;
    if (usedToday >= maxPerDay) {
      throw new DomainError("failed-precondition", `Daily rewarded token cap (${maxPerDay}/day) reached.`);
    }

    const nextWallet: WalletDocument = {
      ...currentWallet,
      freeTokens: currentWallet.freeTokens + 1,
      aiCredits: currentWallet.aiCredits + 1,
      rewardedDay: today,
      rewardedCountToday: usedToday + 1,
      updatedAt: nowMs,
    };

    tx.set(walletRef, nextWallet as unknown as Record<string, unknown>);
    tx.set(eventRef, {
      eventId,
      uid,
      eventType: "REWARDED_AD_GRANT",
      tokenKind: "FREE_TOKEN",
      delta: 1,
      source: "admob_rewarded",
      adUnitId,
      publisherId,
      appVersionCode: typeof input.appVersionCode === "number" && input.appVersionCode > 0 ? input.appVersionCode : 1,
      platform: "android",
      createdAt: nowMs,
    });

    return { alreadyProcessed: false, wallet: nextWallet, eventId };
  });
}

export async function consumeSprayCanTokenHandler(
  db: FirestoreLike,
  uid: string,
  input: {
    eventId?: string;
    source?: string;
    appVersionCode?: number;
  },
  nowMs: number = Date.now(),
  config: HandlerConfig = {}
): Promise<{ alreadyProcessed: boolean; wallet: WalletDocument; tokenKind: "FREE_TOKEN" | "SPRAY_CAN"; eventId: string }> {
  const expectedPublisherId = config.admobPublisherId ?? ADMOB_PUBLISHER_ID;
  if (!uid) throw new DomainError("unauthenticated", "Authentication required.");
  const eventId = (input.eventId ?? crypto.randomUUID()).trim();
  if (!eventId || eventId.length > 128) {
    throw new DomainError("invalid-argument", "Invalid eventId.");
  }

  const walletRef = db.doc(`users/${uid}/wallet/state`);
  const eventRef = db.doc(`users/${uid}/token_events/${eventId}`);

  return db.runTransaction(async (tx) => {
    const existingEvent = await tx.get(eventRef);
    const walletSnap = await tx.get(walletRef);
    const currentWallet = normalizeWallet(uid, walletSnap.data(), nowMs);

    if (existingEvent.exists) {
      const existingKind = existingEvent.data()?.tokenKind === "FREE_TOKEN" ? "FREE_TOKEN" : "SPRAY_CAN";
      return { alreadyProcessed: true, wallet: currentWallet, tokenKind: existingKind, eventId };
    }

    let nextFreeTokens = currentWallet.freeTokens;
    let nextPaidTopUp = currentWallet.paidTopUpCredits;
    let nextAiCredits = currentWallet.aiCredits;
    let consumedKind: "FREE_TOKEN" | "SPRAY_CAN";

    if (currentWallet.freeTokens > 0) {
      nextFreeTokens -= 1;
      nextAiCredits = Math.max(0, nextAiCredits - 1);
      consumedKind = "FREE_TOKEN";
    } else if (currentWallet.paidTopUpCredits > 0) {
      nextPaidTopUp -= 1;
      nextAiCredits = Math.max(0, nextAiCredits - 1);
      consumedKind = "SPRAY_CAN";
    } else if (currentWallet.tier !== "FREE" && currentWallet.aiCredits > 0) {
      nextAiCredits = Math.max(0, nextAiCredits - 1);
      consumedKind = "SPRAY_CAN";
    } else {
      throw new DomainError("failed-precondition", "INSUFFICIENT_CREDITS");
    }

    const nextWallet: WalletDocument = {
      ...currentWallet,
      freeTokens: nextFreeTokens,
      paidTopUpCredits: nextPaidTopUp,
      aiCredits: nextAiCredits,
      hasActivePaidAccess: currentWallet.tier !== "FREE" || nextPaidTopUp > 0,
      updatedAt: nowMs,
    };

    tx.set(walletRef, nextWallet as unknown as Record<string, unknown>);
    tx.set(eventRef, {
      eventId,
      uid,
      eventType: "TOKEN_CONSUME",
      tokenKind: consumedKind,
      delta: -1,
      source: (input.source ?? "nano_banana_ai").trim() || "nano_banana_ai",
      adUnitId: "",
      publisherId: expectedPublisherId,
      appVersionCode: typeof input.appVersionCode === "number" && input.appVersionCode > 0 ? input.appVersionCode : 1,
      platform: "android",
      createdAt: nowMs,
    });

    return { alreadyProcessed: false, wallet: nextWallet, tokenKind: consumedKind, eventId };
  });
}

export async function admobSsvCallbackHandler(
  db: FirestoreLike,
  verifier: AdMobSsvVerifier,
  queryParams: Record<string, string | undefined>,
  nowMs: number = Date.now(),
  config: HandlerConfig = {}
): Promise<{ ok: boolean; status: number; message: string }> {
  const expectedPublisherId = config.admobPublisherId ?? ADMOB_PUBLISHER_ID;
  const signatureOk = await verifier.verify(queryParams);
  if (!signatureOk) {
    return { ok: false, status: 403, message: "Invalid AdMob SSV signature." };
  }
  const uid = (queryParams.user_id ?? "").trim();
  const txId = (queryParams.transaction_id ?? "").trim();
  const adUnitId = (queryParams.ad_unit ?? "").trim();
  if (!uid || !txId || !adUnitId) {
    return { ok: false, status: 400, message: "Missing user_id, transaction_id, or ad_unit." };
  }
  try {
    await recordRewardedAdTokenHandler(
      db,
      uid,
      {
        eventId: `ssv_${txId}`,
        adUnitId,
        publisherId: expectedPublisherId,
      },
      nowMs,
      config
    );
    return { ok: true, status: 200, message: "SSV reward recorded." };
  } catch (err) {
    if (err instanceof DomainError && err.code === "failed-precondition") {
      return { ok: true, status: 200, message: err.message };
    }
    return { ok: false, status: 400, message: err instanceof Error ? err.message : "SSV processing failed." };
  }
}
