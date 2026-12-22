import * as crypto from "node:crypto";
import { App, applicationDefault } from "firebase-admin/app";
import { AdMobSsvVerifier, PlayPurchaseVerifier } from "./handlers";

export function createGooglePlayVerifier(getAppInstance: () => App): PlayPurchaseVerifier {
  return {
    async verify({ packageName, skuId, purchaseToken, productType }) {
      const app = getAppInstance();
      const credential = app.options.credential ?? applicationDefault();
      const token = await credential.getAccessToken();
      const accessToken = token.access_token;
      const encodedPkg = encodeURIComponent(packageName);
      const encodedToken = encodeURIComponent(purchaseToken);

      if (productType === "subs") {
        const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodedPkg}/purchases/subscriptionsv2/tokens/${encodedToken}`;
        const res = await fetch(url, {
          headers: { Authorization: `Bearer ${accessToken}` },
        });
        if (!res.ok) {
          return { valid: false, reason: `Play subscriptionsv2 HTTP ${res.status}` };
        }
        const data = (await res.json()) as {
          subscriptionState?: string;
          latestOrderId?: string;
        };
        const state = data.subscriptionState;
        if (state === "SUBSCRIPTION_STATE_ON_HOLD" || state === "SUBSCRIPTION_STATE_PAUSED") {
          return { valid: false, suspended: true, reason: `Subscription state: ${state}` };
        }
        const valid =
          state === "SUBSCRIPTION_STATE_ACTIVE" ||
          state === "SUBSCRIPTION_STATE_IN_GRACE_PERIOD";
        return {
          valid,
          orderId: data.latestOrderId,
          reason: valid ? undefined : `Unexpected subscriptionState: ${state}`,
        };
      }

      const encodedSku = encodeURIComponent(skuId);
      const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodedPkg}/purchases/products/${encodedSku}/tokens/${encodedToken}`;
      const res = await fetch(url, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      if (!res.ok) {
        return { valid: false, reason: `Play products HTTP ${res.status}` };
      }
      const data = (await res.json()) as {
        purchaseState?: number;
        orderId?: string;
      };
      const valid = data.purchaseState === 0;
      return {
        valid,
        orderId: data.orderId,
        reason: valid ? undefined : `Unexpected purchaseState: ${data.purchaseState}`,
      };
    },
  };
}

export const googleAdMobSsvVerifier: AdMobSsvVerifier = {
  async verify(queryParams) {
    const sigBase64 = queryParams.signature;
    const keyId = queryParams.key_id;
    if (!sigBase64 || !keyId) return false;

    const keysRes = await fetch("https://gstatic.com/admob/reward/verifier-keys.json");
    if (!keysRes.ok) return false;
    const keysJson = (await keysRes.json()) as { keys?: Array<{ keyId: number; pem: string }> };
    const matched = keysJson.keys?.find((k) => String(k.keyId) === String(keyId));
    if (!matched?.pem) return false;

    const signedEntries = Object.entries(queryParams)
      .filter(([k, v]) => k !== "signature" && k !== "key_id" && v !== undefined)
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([k, v]) => `${k}=${v}`)
      .join("&");

    const verifier = crypto.createVerify("SHA256");
    verifier.update(signedEntries);
    verifier.end();
    const derSig = Buffer.from(sigBase64.replace(/-/g, "+").replace(/_/g, "/"), "base64");
    return verifier.verify(matched.pem, derSig);
  },
};
