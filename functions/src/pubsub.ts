import { App, applicationDefault } from "firebase-admin/app";
import { FirestoreLike } from "./handlers";

export const DEFAULT_GCP_PROJECT_ID = "project-graffiti-c3b6d";
export const DEFAULT_CLOUD_EVENTS_TOPIC = "graffiti-cloud-events";
export const DEFAULT_PLAY_RTDN_TOPIC = "graffiti-play-rtdn";
export const DEFAULT_DLQ_TOPIC = "graffiti-cloud-events-dlq";

export type GraffitiCloudEventType =
  | "PLAY_PURCHASE_VERIFIED"
  | "REWARDED_AD_TOKEN_GRANTED"
  | "SPRAY_CAN_TOKEN_CONSUMED"
  | "BLACKBOOK_SYNCED"
  | "USER_ACCOUNT_UPDATED"
  | "CLOUD_SERVER_PING";

export interface GraffitiCloudEvent {
  eventType: GraffitiCloudEventType;
  uid?: string;
  eventId?: string;
  source: "render-api" | "cloud-functions" | "android-app" | "pubsub-rtdn";
  payload?: Record<string, unknown>;
  timestamp: number;
}

export interface PubSubPushEnvelope {
  message?: {
    data?: string;
    messageId?: string;
    publishTime?: string;
    attributes?: Record<string, string>;
  };
  subscription?: string;
}

export interface PubSubPublishResult {
  published: boolean;
  messageId?: string;
  topic: string;
  reason?: string;
}

export interface PubSubConfig {
  projectId: string;
  cloudEventsTopic: string;
  playRtdnTopic: string;
  dlqTopic: string;
  pushToken?: string;
}

export interface PubSubPublisher {
  getConfig(): PubSubConfig;
  publish(
    event: GraffitiCloudEvent,
    topicName?: string,
    attributes?: Record<string, string>
  ): Promise<PubSubPublishResult>;
}

export interface PlayRtdnNotification {
  version?: string;
  packageName?: string;
  eventTimeMillis?: string;
  subscriptionNotification?: {
    version?: string;
    notificationType?: number;
    purchaseToken?: string;
    subscriptionId?: string;
  };
  oneTimeProductNotification?: {
    version?: string;
    notificationType?: number;
    purchaseToken?: string;
    sku?: string;
  };
  voidedPurchaseNotification?: {
    purchaseToken?: string;
    orderId?: string;
    productType?: number;
    refundType?: number;
  };
  testNotification?: {
    version?: string;
  };
}

export function resolvePubSubConfig(env: NodeJS.ProcessEnv = process.env): PubSubConfig {
  return {
    projectId:
      env.GCP_PROJECT_ID?.trim() ||
      env.GOOGLE_CLOUD_PROJECT?.trim() ||
      env.GCLOUD_PROJECT?.trim() ||
      DEFAULT_GCP_PROJECT_ID,
    cloudEventsTopic: env.PUBSUB_CLOUD_EVENTS_TOPIC?.trim() || DEFAULT_CLOUD_EVENTS_TOPIC,
    playRtdnTopic: env.PUBSUB_PLAY_RTDN_TOPIC?.trim() || DEFAULT_PLAY_RTDN_TOPIC,
    dlqTopic: env.PUBSUB_DLQ_TOPIC?.trim() || DEFAULT_DLQ_TOPIC,
    pushToken: env.PUBSUB_PUSH_TOKEN?.trim() || undefined,
  };
}

export function buildTopicResourceName(projectId: string, topicName: string): string {
  return `projects/${projectId}/topics/${topicName}`;
}

export function createGooglePubSubPublisher(
  getAppInstance: () => App,
  config: PubSubConfig = resolvePubSubConfig()
): PubSubPublisher {
  return {
    getConfig(): PubSubConfig {
      return config;
    },
    async publish(
      event: GraffitiCloudEvent,
      topicName: string = config.cloudEventsTopic,
      attributes: Record<string, string> = {}
    ): Promise<PubSubPublishResult> {
      const topic = buildTopicResourceName(config.projectId, topicName);
      try {
        const app = getAppInstance();
        const credential = app.options.credential ?? applicationDefault();
        const token = await credential.getAccessToken();
        const dataBase64 = Buffer.from(JSON.stringify(event), "utf8").toString("base64");
        const url = `https://pubsub.googleapis.com/v1/${topic}:publish`;

        const res = await fetch(url, {
          method: "POST",
          headers: {
            Authorization: `Bearer ${token.access_token}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            messages: [
              {
                data: dataBase64,
                attributes: {
                  eventType: event.eventType,
                  source: event.source,
                  ...(event.uid ? { uid: event.uid } : {}),
                  ...attributes,
                },
              },
            ],
          }),
        });

        if (!res.ok) {
          const errText = (await res.text()).slice(0, 240);
          return {
            published: false,
            topic,
            reason: `Pub/Sub publish HTTP ${res.status}: ${errText}`,
          };
        }

        const json = (await res.json()) as { messageIds?: string[] };
        return {
          published: true,
          topic,
          messageId: json.messageIds?.[0],
        };
      } catch (err) {
        return {
          published: false,
          topic,
          reason: err instanceof Error ? err.message : "Pub/Sub publish error",
        };
      }
    },
  };
}

export function decodePubSubJson<T = Record<string, unknown>>(
  envelope: PubSubPushEnvelope
): { ok: true; data: T; messageId: string; attributes: Record<string, string>; subscription: string } | { ok: false; error: string } {
  const msg = envelope?.message;
  if (!msg || typeof msg.data !== "string" || msg.data.trim().length === 0) {
    return { ok: false, error: "Missing Pub/Sub message.data payload." };
  }
  try {
    const raw = Buffer.from(msg.data, "base64").toString("utf8");
    const parsed = JSON.parse(raw) as T;
    return {
      ok: true,
      data: parsed,
      messageId: msg.messageId ?? "unknown",
      attributes: msg.attributes ?? {},
      subscription: envelope.subscription ?? "unknown",
    };
  } catch {
    return { ok: false, error: "Invalid base64 or JSON inside Pub/Sub message.data." };
  }
}

export function verifyPubSubPushToken(
  expectedToken: string | undefined,
  authHeader: string | undefined,
  queryToken: string | undefined
): boolean {
  if (!expectedToken) return true;
  if (queryToken && queryToken.trim() === expectedToken) return true;
  if (authHeader) {
    const match = /^Bearer\s+(.+)$/i.exec(authHeader.trim());
    if (match && match[1].trim() === expectedToken) return true;
  }
  return false;
}

export async function recordCloudEventAudit(
  db: FirestoreLike,
  docId: string,
  event: Record<string, unknown>,
  nowMs: number = Date.now()
): Promise<void> {
  const safeId = docId.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 120) || `evt_${nowMs}`;
  const ref = db.doc(`cloud_events/${safeId}`);
  await db.runTransaction(async (tx) => {
    const existing = await tx.get(ref);
    if (existing.exists) return;
    tx.set(ref, {
      ...event,
      receivedAt: nowMs,
    });
  });
}

export async function handlePlayRtdnEvent(
  db: FirestoreLike,
  notification: PlayRtdnNotification,
  messageId: string,
  nowMs: number = Date.now()
): Promise<{ handled: boolean; kind: string; summary: string }> {
  if (notification.testNotification) {
    await recordCloudEventAudit(db, `rtdn_${messageId}`, {
      kind: "TEST",
      packageName: notification.packageName ?? "",
      messageId,
      version: notification.testNotification.version ?? "",
    }, nowMs);
    return { handled: true, kind: "TEST", summary: "Google Play RTDN test notification acknowledged." };
  }

  if (notification.subscriptionNotification) {
    const sub = notification.subscriptionNotification;
    await recordCloudEventAudit(db, `rtdn_${messageId}`, {
      kind: "SUBSCRIPTION",
      packageName: notification.packageName ?? "",
      subscriptionId: sub.subscriptionId ?? "",
      notificationType: sub.notificationType ?? 0,
      hasPurchaseToken: Boolean(sub.purchaseToken),
      messageId,
    }, nowMs);
    return {
      handled: true,
      kind: "SUBSCRIPTION",
      summary: `RTDN subscription notification (${sub.subscriptionId ?? "unknown"}, type=${sub.notificationType ?? 0}) recorded.`,
    };
  }

  if (notification.oneTimeProductNotification) {
    const prod = notification.oneTimeProductNotification;
    await recordCloudEventAudit(db, `rtdn_${messageId}`, {
      kind: "ONE_TIME_PRODUCT",
      packageName: notification.packageName ?? "",
      sku: prod.sku ?? "",
      notificationType: prod.notificationType ?? 0,
      hasPurchaseToken: Boolean(prod.purchaseToken),
      messageId,
    }, nowMs);
    return {
      handled: true,
      kind: "ONE_TIME_PRODUCT",
      summary: `RTDN product notification (${prod.sku ?? "unknown"}, type=${prod.notificationType ?? 0}) recorded.`,
    };
  }

  if (notification.voidedPurchaseNotification) {
    const voided = notification.voidedPurchaseNotification;
    await recordCloudEventAudit(db, `rtdn_${messageId}`, {
      kind: "VOIDED_PURCHASE",
      packageName: notification.packageName ?? "",
      orderId: voided.orderId ?? "",
      productType: voided.productType ?? 0,
      refundType: voided.refundType ?? 0,
      hasPurchaseToken: Boolean(voided.purchaseToken),
      messageId,
    }, nowMs);
    return {
      handled: true,
      kind: "VOIDED_PURCHASE",
      summary: `RTDN voided purchase (${voided.orderId ?? "unknown"}) recorded.`,
    };
  }

  await recordCloudEventAudit(db, `rtdn_${messageId}`, {
    kind: "UNKNOWN",
    packageName: notification.packageName ?? "",
    messageId,
  }, nowMs);
  return { handled: true, kind: "UNKNOWN", summary: "RTDN event acknowledged." };
}
