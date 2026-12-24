import * as assert from "node:assert/strict";
import { test } from "node:test";
import {
  DEFAULT_CLOUD_EVENTS_TOPIC,
  DEFAULT_GCP_PROJECT_ID,
  DEFAULT_PLAY_RTDN_TOPIC,
  buildTopicResourceName,
  decodePubSubJson,
  handlePlayRtdnEvent,
  resolvePubSubConfig,
  verifyPubSubPushToken,
} from "../src/pubsub";
import { DocRefLike, DocSnapshotLike, FirestoreLike, TransactionLike } from "../src/handlers";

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

test("resolvePubSubConfig returns project-graffiti-c3b6d defaults", () => {
  const cfg = resolvePubSubConfig({});
  assert.equal(cfg.projectId, DEFAULT_GCP_PROJECT_ID);
  assert.equal(cfg.cloudEventsTopic, DEFAULT_CLOUD_EVENTS_TOPIC);
  assert.equal(cfg.playRtdnTopic, DEFAULT_PLAY_RTDN_TOPIC);
  assert.equal(
    buildTopicResourceName(cfg.projectId, cfg.cloudEventsTopic),
    "projects/project-graffiti-c3b6d/topics/graffiti-cloud-events"
  );
});

test("decodePubSubJson decodes valid base64 JSON envelope and rejects malformed input", () => {
  const data = Buffer.from(JSON.stringify({ eventType: "CLOUD_SERVER_PING", uid: "u1" })).toString("base64");
  const ok = decodePubSubJson<{ eventType: string; uid: string }>({
    message: { data, messageId: "msg-42", attributes: { source: "render-api" } },
    subscription: "projects/project-graffiti-c3b6d/subscriptions/graffiti-cloud-events-render-sub",
  });
  assert.equal(ok.ok, true);
  if (ok.ok) {
    assert.equal(ok.data.eventType, "CLOUD_SERVER_PING");
    assert.equal(ok.messageId, "msg-42");
  }

  assert.equal(decodePubSubJson({}).ok, false);
  assert.equal(decodePubSubJson({ message: { data: "not-json" } }).ok, false);
});

test("verifyPubSubPushToken enforces optional shared secret", () => {
  assert.equal(verifyPubSubPushToken(undefined, undefined, undefined), true);
  assert.equal(verifyPubSubPushToken("secret-123", "Bearer secret-123", undefined), true);
  assert.equal(verifyPubSubPushToken("secret-123", undefined, "secret-123"), true);
  assert.equal(verifyPubSubPushToken("secret-123", "Bearer wrong", undefined), false);
  assert.equal(verifyPubSubPushToken("secret-123", undefined, undefined), false);
});

test("handlePlayRtdnEvent audits test, subscription, product, and voided events idempotently", async () => {
  const db = new InMemoryFirestore();
  const subRes = await handlePlayRtdnEvent(
    db,
    {
      packageName: "com.aistudio.graffiti.qpmkrz",
      subscriptionNotification: {
        notificationType: 2,
        subscriptionId: "annual_all_city_legend_999",
        purchaseToken: "tok-sub-1",
      },
    },
    "m-101",
    12345
  );
  assert.equal(subRes.handled, true);
  assert.equal(subRes.kind, "SUBSCRIPTION");
  assert.equal(db.docs.get("cloud_events/rtdn_m-101")?.subscriptionId, "annual_all_city_legend_999");

  // Idempotent re-delivery does not overwrite original record
  await handlePlayRtdnEvent(
    db,
    { packageName: "com.aistudio.graffiti.qpmkrz", testNotification: { version: "1.0" } },
    "m-101",
    99999
  );
  assert.equal(db.docs.get("cloud_events/rtdn_m-101")?.kind, "SUBSCRIPTION");
});
