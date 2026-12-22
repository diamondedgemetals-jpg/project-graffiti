import { getApp, getApps, initializeApp } from "firebase-admin/app";
import { getFirestore } from "firebase-admin/firestore";
import { HttpsError, onCall, onRequest } from "firebase-functions/v2/https";
import { FIRESTORE_DATABASE_ID } from "./catalog";
import {
  DomainError,
  admobSsvCallbackHandler,
  consumeSprayCanTokenHandler,
  recordRewardedAdTokenHandler,
  verifyPlayPurchaseHandler,
} from "./handlers";
import { createGooglePlayVerifier, googleAdMobSsvVerifier } from "./verifiers";

const app = getApps().length > 0 ? getApp() : initializeApp();
const db = getFirestore(app, FIRESTORE_DATABASE_ID);
const googlePlayVerifier = createGooglePlayVerifier(() => app);

function mapDomainError(err: unknown): HttpsError {
  if (err instanceof DomainError) {
    return new HttpsError(err.code, err.message);
  }
  return new HttpsError("internal", err instanceof Error ? err.message : "Internal error");
}

export const verifyPlayPurchase = onCall(async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Authentication required.");
  try {
    return await verifyPlayPurchaseHandler(db, googlePlayVerifier, uid, request.data ?? {});
  } catch (err) {
    throw mapDomainError(err);
  }
});

export const recordRewardedAdToken = onCall(async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Authentication required.");
  try {
    return await recordRewardedAdTokenHandler(db, uid, request.data ?? {});
  } catch (err) {
    throw mapDomainError(err);
  }
});

export const consumeSprayCanToken = onCall(async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Authentication required.");
  try {
    return await consumeSprayCanTokenHandler(db, uid, request.data ?? {});
  } catch (err) {
    throw mapDomainError(err);
  }
});

export const admobSsvCallback = onRequest(async (req, res) => {
  const queryParams: Record<string, string | undefined> = {};
  for (const [k, v] of Object.entries(req.query)) {
    queryParams[k] = typeof v === "string" ? v : undefined;
  }
  const outcome = await admobSsvCallbackHandler(db, googleAdMobSsvVerifier, queryParams);
  res.status(outcome.status).json({ ok: outcome.ok, message: outcome.message });
});
