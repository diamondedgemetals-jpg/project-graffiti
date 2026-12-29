import * as assert from "node:assert/strict";
import { AddressInfo } from "node:net";
import { test } from "node:test";
import { AiHandlerDeps, DEFAULT_STICKER_MODEL, DEFAULT_TEXT_MODEL } from "../src/ai";
import { ADMOB_PUBLISHER_ID } from "../src/catalog";
import { DocRefLike, DocSnapshotLike, DomainError, FirestoreLike, TransactionLike } from "../src/handlers";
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
  fn: (baseUrl: string) => Promise<void>,
  aiDeps?: AiHandlerDeps
): Promise<void> {
  const db = new InMemoryFirestore();
  const server = createAppServer({
    isConfigured: () => true,
    getDb: () => db,
    verifyIdToken: async (token) => {
      if (token === "valid-token") return "uid-123";
      throw new DomainError("unauthenticated", "Invalid or expired Firebase ID token.");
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
    aiDeps,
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

test("POST /api/ai/* routes return 401 when unauthenticated (missing or invalid Bearer token)", async () => {
  const endpoints = [
    "/api/ai/sticker",
    "/api/ai/graffiti-art",
    "/api/ai/design",
    "/api/ai/tags",
  ];

  await withServer(
    async (baseUrl) => {
      for (const path of endpoints) {
        const missingHeader = await fetch(`${baseUrl}${path}`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ prompt: "Neon wildstyle burner" }),
        });
        assert.equal(missingHeader.status, 401, `${path} missing auth should return 401`);
        const missingBody = (await missingHeader.json()) as { ok: boolean };
        assert.equal(missingBody.ok, false);

        const badToken = await fetch(`${baseUrl}${path}`, {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            Authorization: "Bearer bad-token",
          },
          body: JSON.stringify({ prompt: "Neon wildstyle burner" }),
        });
        assert.equal(badToken.status, 401, `${path} bad token should return 401`);
        const badBody = (await badToken.json()) as { ok: boolean; code: string };
        assert.equal(badBody.ok, false);
        assert.equal(badBody.code, "unauthenticated");
      }
    },
    {
      apiKey: "test-gemini-key",
      fetchImpl: async () => {
        throw new Error("fetchImpl must not be called when unauthenticated");
      },
    }
  );
});

test("POST /api/ai/sticker and /api/ai/graffiti-art return 200 with imageBase64 and mimeType on valid Bearer token", async () => {
  let lastRequestBody: Record<string, unknown> = {};
  const mockAiDeps: AiHandlerDeps = {
    apiKey: "test-gemini-key",
    fetchImpl: async (_url, init) => {
      lastRequestBody = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      return new Response(
        JSON.stringify({
          candidates: [
            {
              finishReason: "STOP",
              content: {
                parts: [
                  {
                    inlineData: {
                      mimeType: "image/png",
                      data: "aW1hZ2UtZGF0YQ==",
                    },
                  },
                ],
              },
            },
          ],
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    },
  };

  await withServer(async (baseUrl) => {
    const stickerRes = await fetch(`${baseUrl}/api/ai/sticker`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-token",
      },
      body: JSON.stringify({ prompt: "Chrome spray can mascot sticker" }),
    });
    assert.equal(stickerRes.status, 200);
    const stickerBody = (await stickerRes.json()) as {
      ok: boolean;
      model: string;
      mimeType: string;
      imageBase64: string;
    };
    assert.equal(stickerBody.ok, true);
    assert.equal(stickerBody.model, DEFAULT_STICKER_MODEL);
    assert.equal(stickerBody.mimeType, "image/png");
    assert.equal(stickerBody.imageBase64, "aW1hZ2UtZGF0YQ==");

    const artRes = await fetch(`${baseUrl}/api/ai/graffiti-art`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-token",
      },
      body: JSON.stringify({ prompt: "Wildstyle KING mural" }),
    });
    assert.equal(artRes.status, 200);
    const artBody = (await artRes.json()) as {
      ok: boolean;
      model: string;
      mimeType: string;
      imageBase64: string;
    };
    assert.equal(artBody.ok, true);
    assert.equal(artBody.model, DEFAULT_STICKER_MODEL);
    assert.equal(artBody.mimeType, "image/png");
    assert.equal(artBody.imageBase64, "aW1hZ2UtZGF0YQ==");
    const genConfig = lastRequestBody.generationConfig as {
      imageConfig: { aspectRatio: string; imageSize: string };
    };
    assert.equal(genConfig.imageConfig.aspectRatio, "16:9");
    assert.equal(genConfig.imageConfig.imageSize, "4K");
    assert.ok(lastRequestBody.systemInstruction);
  }, mockAiDeps);
});

test("POST /api/ai/design and /api/ai/tags return 200 with model and text on valid Bearer token", async () => {
  const mockAiDeps: AiHandlerDeps = {
    apiKey: "test-gemini-key",
    fetchImpl: async (url) => {
      const text = String(url).includes("generateContent")
        ? "{\"palette\":[\"#FF00FF\",\"#00FFFF\"]}"
        : "{}";
      return new Response(
        JSON.stringify({
          candidates: [
            {
              finishReason: "STOP",
              content: {
                parts: [{ text }],
              },
            },
          ],
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    },
  };

  await withServer(async (baseUrl) => {
    const designRes = await fetch(`${baseUrl}/api/ai/design`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-token",
      },
      body: JSON.stringify({ prompt: "Design a cyberpunk wildstyle piece", temperature: 0.7 }),
    });
    assert.equal(designRes.status, 200);
    const designBody = (await designRes.json()) as {
      ok: boolean;
      model: string;
      text: string;
    };
    assert.equal(designBody.ok, true);
    assert.equal(designBody.model, DEFAULT_TEXT_MODEL);
    assert.equal(designBody.text, "{\"palette\":[\"#FF00FF\",\"#00FFFF\"]}");

    const tagsRes = await fetch(`${baseUrl}/api/ai/tags`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-token",
      },
      body: JSON.stringify({ prompt: "Suggest tags for brick wall mural" }),
    });
    assert.equal(tagsRes.status, 200);
    const tagsBody = (await tagsRes.json()) as {
      ok: boolean;
      model: string;
      text: string;
    };
    assert.equal(tagsBody.ok, true);
    assert.equal(tagsBody.model, DEFAULT_TEXT_MODEL);
    assert.equal(tagsBody.text, "{\"palette\":[\"#FF00FF\",\"#00FFFF\"]}");
  }, mockAiDeps);
});

test("POST /api/ai/* routes return 400 on validation errors", async () => {
  await withServer(
    async (baseUrl) => {
      const blankPrompt = await fetch(`${baseUrl}/api/ai/sticker`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer valid-token",
        },
        body: JSON.stringify({ prompt: "   " }),
      });
      assert.equal(blankPrompt.status, 400);
      assert.equal(((await blankPrompt.json()) as { code: string }).code, "invalid-argument");

      const badModel = await fetch(`${baseUrl}/api/ai/design`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer valid-token",
        },
        body: JSON.stringify({ prompt: "Valid prompt", model: "unlisted-model" }),
      });
      assert.equal(badModel.status, 400);
      assert.equal(((await badModel.json()) as { code: string }).code, "invalid-argument");

      const badAspect = await fetch(`${baseUrl}/api/ai/sticker`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer valid-token",
        },
        body: JSON.stringify({ prompt: "Valid prompt", aspectRatio: "21:9" }),
      });
      assert.equal(badAspect.status, 400);

      const badTemp = await fetch(`${baseUrl}/api/ai/tags`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer valid-token",
        },
        body: JSON.stringify({ prompt: "Valid prompt", temperature: 3.5 }),
      });
      assert.equal(badTemp.status, 400);
    },
    { apiKey: "test-gemini-key" }
  );
});

test("POST /api/ai/* routes return 422 on safety block without falling back across models", async () => {
  let fetchCalls = 0;
  const safetyAiDeps: AiHandlerDeps = {
    apiKey: "test-gemini-key",
    fetchImpl: async () => {
      fetchCalls += 1;
      return new Response(
        JSON.stringify({
          promptFeedback: {
            blockReason: "SAFETY",
            blockReasonMessage: "Blocked by safety filter.",
          },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    },
  };

  await withServer(async (baseUrl) => {
    for (const path of ["/api/ai/sticker", "/api/ai/graffiti-art", "/api/ai/design", "/api/ai/tags"]) {
      const before = fetchCalls;
      const res = await fetch(`${baseUrl}${path}`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer valid-token",
        },
        body: JSON.stringify({ prompt: "Blocked prompt" }),
      });
      assert.equal(res.status, 422, `${path} should return 422 on safety block`);
      assert.equal(fetchCalls - before, 1, `${path} must not fall back across models on safety block`);
      const body = (await res.json()) as { ok: boolean; code: string; error: string };
      assert.equal(body.ok, false);
      assert.equal(body.code, "SAFETY");
      assert.equal(body.error, "Blocked by safety filter.");
    }
  }, safetyAiDeps);
});

test("POST /api/ai/* routes return 503 AI_NOT_CONFIGURED when apiKey is empty and GEMINI_API_KEY is unset", async () => {
  const prevGeminiKey = process.env.GEMINI_API_KEY;
  delete process.env.GEMINI_API_KEY;

  try {
    await withServer(
      async (baseUrl) => {
        const healthRes = await fetch(`${baseUrl}/healthz`);
        assert.equal(healthRes.status, 200);
        const healthBody = (await healthRes.json()) as { aiConfigured: boolean };
        assert.equal(healthBody.aiConfigured, false);

        for (const path of ["/api/ai/sticker", "/api/ai/graffiti-art", "/api/ai/design", "/api/ai/tags"]) {
          const res = await fetch(`${baseUrl}${path}`, {
            method: "POST",
            headers: {
              "Content-Type": "application/json",
              Authorization: "Bearer valid-token",
            },
            body: JSON.stringify({ prompt: "Neon wildstyle piece" }),
          });
          assert.equal(res.status, 503, `${path} should return 503 when API key is missing`);
          const body = (await res.json()) as { ok: boolean; code: string };
          assert.equal(body.ok, false);
          assert.equal(body.code, "AI_NOT_CONFIGURED");
        }
      },
      { apiKey: "" }
    );
  } finally {
    if (prevGeminiKey !== undefined) {
      process.env.GEMINI_API_KEY = prevGeminiKey;
    } else {
      delete process.env.GEMINI_API_KEY;
    }
  }
});
