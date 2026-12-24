import { App, getApp, getApps, initializeApp } from "firebase-admin/app";
import { Firestore, getFirestore } from "firebase-admin/firestore";
import { defineInt, defineString } from "firebase-functions/params";
import { onInit, setGlobalOptions } from "firebase-functions/v2";
import { HttpsError, onCall, onRequest } from "firebase-functions/v2/https";
import { onMessagePublished } from "firebase-functions/v2/pubsub";
import {
  ADMOB_PUBLISHER_ID,
  ANDROID_PACKAGE_NAME,
  FIRESTORE_DATABASE_ID,
  MAX_REWARDED_CREDITS_PER_DAY,
} from "./catalog";
import {
  DomainError,
  HandlerConfig,
  PlayPurchaseVerifier,
  admobSsvCallbackHandler,
  consumeSprayCanTokenHandler,
  recordRewardedAdTokenHandler,
  verifyPlayPurchaseHandler,
} from "./handlers";
import { createGooglePlayVerifier, googleAdMobSsvVerifier } from "./verifiers";
import {
  DEFAULT_CLOUD_EVENTS_TOPIC,
  DEFAULT_PLAY_RTDN_TOPIC,
  PlayRtdnNotification,
  handlePlayRtdnEvent,
  recordCloudEventAudit,
} from "./pubsub";

// V2 global runtime defaults: cost-parity with Gen 1 CPU allocation + bounded scale
setGlobalOptions({
  region: "us-central1",
  cpu: "gcf_gen1",
  maxInstances: 10,
});

// Parameterized configuration (never call .value() at module load scope)
const firestoreDatabaseIdParam = defineString("FIRESTORE_DATABASE_ID", {
  default: FIRESTORE_DATABASE_ID,
  description: "Named Cloud Firestore database ID for Project Graffiti wallets and token ledger",
});

const androidPackageNameParam = defineString("ANDROID_PACKAGE_NAME", {
  default: ANDROID_PACKAGE_NAME,
  description: "Expected Google Play Android package name for purchase verification",
});

const admobPublisherIdParam = defineString("ADMOB_PUBLISHER_ID", {
  default: ADMOB_PUBLISHER_ID,
  description: "Authorized AdMob publisher ID for rewarded ad SSV and token grants",
});

const maxRewardedCreditsPerDayParam = defineInt("MAX_REWARDED_CREDITS_PER_DAY", {
  default: MAX_REWARDED_CREDITS_PER_DAY,
  description: "Maximum free rewarded-ad spray-can tokens granted per UTC day per user",
});

interface FunctionsRuntime {
  app: App;
  db: Firestore;
  playVerifier: PlayPurchaseVerifier;
  handlerConfig: HandlerConfig;
}

let runtime: FunctionsRuntime | null = null;

function initRuntime(): FunctionsRuntime {
  if (runtime) return runtime;
  const app = getApps().length > 0 ? getApp() : initializeApp();
  const databaseId = firestoreDatabaseIdParam.value().trim() || FIRESTORE_DATABASE_ID;
  const db = getFirestore(app, databaseId);
  const playVerifier = createGooglePlayVerifier(() => app);
  const handlerConfig: HandlerConfig = {
    androidPackageName: androidPackageNameParam.value().trim() || ANDROID_PACKAGE_NAME,
    admobPublisherId: admobPublisherIdParam.value().trim() || ADMOB_PUBLISHER_ID,
    maxRewardedCreditsPerDay: maxRewardedCreditsPerDayParam.value(),
  };
  runtime = { app, db, playVerifier, handlerConfig };
  return runtime;
}

// Deferred initialization after deployment parameter resolution
onInit(() => {
  initRuntime();
});

function mapDomainError(err: unknown): HttpsError {
  if (err instanceof DomainError) {
    return new HttpsError(err.code, err.message);
  }
  return new HttpsError("internal", err instanceof Error ? err.message : "Internal error");
}

export const verifyPlayPurchase = onCall(async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const { db, playVerifier, handlerConfig } = initRuntime();
  try {
    return await verifyPlayPurchaseHandler(db, playVerifier, uid, request.data ?? {}, Date.now(), handlerConfig);
  } catch (err) {
    throw mapDomainError(err);
  }
});

export const recordRewardedAdToken = onCall(async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const { db, handlerConfig } = initRuntime();
  try {
    return await recordRewardedAdTokenHandler(db, uid, request.data ?? {}, Date.now(), handlerConfig);
  } catch (err) {
    throw mapDomainError(err);
  }
});

export const consumeSprayCanToken = onCall(async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const { db, handlerConfig } = initRuntime();
  try {
    return await consumeSprayCanTokenHandler(db, uid, request.data ?? {}, Date.now(), handlerConfig);
  } catch (err) {
    throw mapDomainError(err);
  }
});

export const admobSsvCallback = onRequest(async (req, res) => {
  const { db, handlerConfig } = initRuntime();
  const queryParams: Record<string, string | undefined> = {};
  for (const [k, v] of Object.entries(req.query)) {
    queryParams[k] = typeof v === "string" ? v : undefined;
  }
  const outcome = await admobSsvCallbackHandler(db, googleAdMobSsvVerifier, queryParams, Date.now(), handlerConfig);
  res.status(outcome.status).json({ ok: outcome.ok, message: outcome.message });
});

export const onGraffitiCloudEvent = onMessagePublished(DEFAULT_CLOUD_EVENTS_TOPIC, async (event) => {
  const { db } = initRuntime();
  const messageId = event.data.message.messageId || `fn_${Date.now()}`;
  const raw = event.data.message.data
    ? Buffer.from(event.data.message.data, "base64").toString("utf8")
    : "{}";
  let parsed: Record<string, unknown> = {};
  try {
    parsed = JSON.parse(raw) as Record<string, unknown>;
  } catch {
    parsed = { raw };
  }
  await recordCloudEventAudit(db, `evt_${messageId}`, {
    subscription: "cloud_functions_v2",
    attributes: event.data.message.attributes ?? {},
    data: parsed,
    messageId,
  });
});

export const onPlayRtdnEvent = onMessagePublished(DEFAULT_PLAY_RTDN_TOPIC, async (event) => {
  const { db } = initRuntime();
  const messageId = event.data.message.messageId || `rtdn_${Date.now()}`;
  const raw = event.data.message.data
    ? Buffer.from(event.data.message.data, "base64").toString("utf8")
    : "{}";
  let notification: PlayRtdnNotification = {};
  try {
    notification = JSON.parse(raw) as PlayRtdnNotification;
  } catch {
    notification = {};
  }
  await handlePlayRtdnEvent(db, notification, messageId);
});
