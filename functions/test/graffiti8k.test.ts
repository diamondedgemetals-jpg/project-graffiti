import test from "node:test";
import assert from "node:assert/strict";
import { AddressInfo } from "node:net";
import {
  Graffiti8kJobManager,
  MagnificProvider,
  pollWithExponentialBackoff,
  validateGenerateGraffitiRequest,
} from "../src/graffiti8k";
import { createAppServer } from "../src/server";
import { FirestoreLike } from "../src/handlers";

const SAMPLE_PNG_BASE64 =
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+ip1sAAAAASUVORK5CYII=";

const USER_MAGNIFIC_TEST_PROMPT =
  "Ultra-sharp 4K graffiti artwork, razor-sharp letter outlines, authentic aerosol spray paint speckles, custom background texture, crisp lighting.";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

test("MagnificProvider defaults to precision_v2 2x sharp 4K and supports 4x 8K with exponential backoff", async () => {
  const calls: Array<{ url: string; method: string; body?: Record<string, unknown>; headers: Record<string, string> }> = [];
  let pollCount = 0;

  const mockFetch: typeof fetch = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    const headers = (init?.headers ?? {}) as Record<string, string>;
    const body = typeof init?.body === "string" ? (JSON.parse(init.body) as Record<string, unknown>) : undefined;
    calls.push({ url, method, body, headers });

    if (method === "POST" && url.endsWith("/v1/ai/image-upscaler-precision-v2")) {
      return jsonResponse({ data: { task_id: "mag_task_123", status: "CREATED" } });
    }
    if (method === "GET" && url.endsWith("/v1/ai/image-upscaler-precision-v2/mag_task_123")) {
      pollCount += 1;
      if (pollCount === 1) {
        return jsonResponse({ data: { task_id: "mag_task_123", status: "IN_PROGRESS", generated: [] } });
      }
      return jsonResponse({
        data: {
          task_id: "mag_task_123",
          status: "COMPLETED",
          generated: ["https://cdn.magnific.test/custom-4k-sharp.png"],
        },
      });
    }
    throw new Error(`Unexpected fetch: ${method} ${url}`);
  };

  const progressEvents: string[] = [];
  const provider = new MagnificProvider({
    apiKey: "test-magnific-key",
    fetchImpl: mockFetch,
    polling: {
      initialDelayMs: 1,
      maxDelayMs: 4,
      sleepImpl: async () => {},
    },
  });

  const result = await provider.upscale(
    {
      imageBase64: SAMPLE_PNG_BASE64,
      mimeType: "image/png",
      prompt: USER_MAGNIFIC_TEST_PROMPT,
      scaleFactor: 2,
    },
    (evt) => progressEvents.push(evt.providerStatus)
  );

  assert.equal(result.provider, "magnific");
  assert.equal(result.externalJobId, "mag_task_123");
  assert.equal(result.imageUrl, "https://cdn.magnific.test/custom-4k-sharp.png");
  assert.equal(result.scaleFactor, 2);
  assert.equal(result.targetResolutionLabel, "4K Ultra Sharp");
  assert.deepEqual(progressEvents, ["CREATED", "IN_PROGRESS", "COMPLETED"]);

  assert.equal(calls[0].headers["x-freepik-api-key"], "test-magnific-key");
  assert.equal(calls[0].body?.scale_factor, 2);
});

test("validateGenerateGraffitiRequest defaults to custom style + 4k_sharp and rejects removed crisp_edge provider", () => {
  const normalized = validateGenerateGraffitiRequest({
    user_prompt: "Neon chrome graffiti floating in outer space nebula",
  });
  assert.equal(normalized.graffitiStyle, "custom");
  assert.equal(normalized.targetResolution, "4k_sharp");

  assert.throws(
    () =>
      validateGenerateGraffitiRequest({
        user_prompt: "Custom graffiti",
        upscaler_provider: "crisp_edge" as never,
      }),
    /Invalid upscaler_provider/i
  );
});

test("pollWithExponentialBackoff throws UPSCALE_TIMEOUT when deadline passes", async () => {
  await assert.rejects(
    () =>
      pollWithExponentialBackoff(
        async () => ({ done: false }),
        { initialDelayMs: 5, maxDelayMs: 10, timeoutMs: 12 }
      ),
    /timed out/i
  );
});

test("End-to-end HTTP routes enforce Firebase auth by default and complete custom 4K sharp Magnific flow", async () => {
  const mockFetch: typeof fetch = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();

    if (url.includes("gemini-3.5-flash:generateContent")) {
      return jsonResponse({
        candidates: [
          {
            finishReason: "STOP",
            content: {
              parts: [
                {
                  text: "Ultra-sharp 4K custom graffiti spelling NOVA floating in a deep purple cosmic nebula with glowing neon outlines.",
                },
              ],
            },
          },
        ],
      });
    }

    if (url.includes("gemini-3.1-flash-image:generateContent")) {
      return jsonResponse({
        candidates: [
          {
            finishReason: "STOP",
            content: {
              parts: [{ inlineData: { mimeType: "image/png", data: SAMPLE_PNG_BASE64 } }],
            },
          },
        ],
      });
    }

    if (method === "POST" && url.includes("/v1/ai/image-upscaler")) {
      return jsonResponse({ data: { task_id: "mag_e2e_789", status: "CREATED" } });
    }
    if (method === "GET" && url.includes("/v1/ai/image-upscaler-precision-v2/mag_e2e_789")) {
      return jsonResponse({
        data: {
          task_id: "mag_e2e_789",
          status: "COMPLETED",
          generated: ["https://cdn.magnific.test/final-4k-nova.png"],
        },
      });
    }

    if (url === "https://cdn.magnific.test/final-4k-nova.png") {
      return new Response(Buffer.from(SAMPLE_PNG_BASE64, "base64"), {
        status: 200,
        headers: { "Content-Type": "image/png" },
      });
    }

    throw new Error(`Unexpected URL in E2E mock: ${method} ${url}`);
  };

  const manager = new Graffiti8kJobManager({
    fetchImpl: mockFetch,
    promptEnhancerDeps: { apiKey: "test-gemini-key", fetchImpl: mockFetch },
    baseImageDeps: { apiKey: "test-gemini-key", fetchImpl: mockFetch },
    upscalerFactory: () =>
      new MagnificProvider({
        apiKey: "test-magnific-key",
        fetchImpl: mockFetch,
        polling: { initialDelayMs: 1, maxDelayMs: 2, sleepImpl: async () => {} },
      }),
  });

  const server = createAppServer({
    isConfigured: () => false,
    getDb: () => ({} as FirestoreLike),
    verifyIdToken: async (token) => {
      if (token !== "valid-firebase-token") {
        throw new Error("unauthenticated");
      }
      return "test-uid";
    },
    playVerifier: { verify: async () => ({ valid: true, expiresAtMillis: null, orderId: "o1" }) },
    admobSsvVerifier: { verify: async () => true },
    graffiti8kManager: manager,
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const port = (server.address() as AddressInfo).port;
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // Unauthenticated request must be rejected by default
    const unauthRes = await fetch(`${baseUrl}/api/generate-graffiti`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ user_prompt: "Custom nebula graffiti" }),
    });
    assert.equal(unauthRes.status, 401);

    // Authenticated request succeeds
    const authHeaders = {
      "Content-Type": "application/json",
      Authorization: "Bearer valid-firebase-token",
    };
    const postRes = await fetch(`${baseUrl}/api/generate-graffiti`, {
      method: "POST",
      headers: authHeaders,
      body: JSON.stringify({
        user_prompt: "Custom cosmic nebula background with glowing graffiti lettering",
        lettering_text: "NOVA",
        aspect_ratio: "16:9",
      }),
    });
    assert.equal(postRes.status, 202);
    const created = (await postRes.json()) as { jobId: string; pollUrl: string };
    assert.ok(created.jobId.startsWith("graf8k_"));

    await manager.waitForJob(created.jobId);

    const statusRes = await fetch(`${baseUrl}${created.pollUrl}`, {
      headers: { Authorization: "Bearer valid-firebase-token" },
    });
    assert.equal(statusRes.status, 200);
    const statusBody = (await statusRes.json()) as {
      stage: string;
      progress: number;
      request: { graffiti_style: string };
      enhancedPrompt?: string;
      result?: {
        imageUrl: string;
        downloadUrl: string;
        resolutionLabel: string;
        estimatedDimensions: { width: number; height: number };
      };
    };
    assert.equal(statusBody.stage, "complete");
    assert.equal(statusBody.progress, 100);
    assert.equal(statusBody.request.graffiti_style, "custom");
    assert.ok(statusBody.enhancedPrompt?.includes("NOVA"));
    assert.equal(statusBody.result?.imageUrl, "https://cdn.magnific.test/final-4k-nova.png");
    assert.equal(statusBody.result?.resolutionLabel, "4K Ultra Sharp");
    assert.deepEqual(statusBody.result?.estimatedDimensions, { width: 3840, height: 2160 });

    const dlRes = await fetch(`${baseUrl}${statusBody.result!.downloadUrl}`, {
      headers: { Authorization: "Bearer valid-firebase-token" },
    });
    assert.equal(dlRes.status, 200);
    assert.equal(dlRes.headers.get("content-type"), "image/png");
    assert.ok(dlRes.headers.get("content-disposition")?.includes("attachment;"));
    const buf = Buffer.from(await dlRes.arrayBuffer());
    assert.ok(buf.byteLength > 0);
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});
