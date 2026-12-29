import test from "node:test";
import assert from "node:assert/strict";
import { AddressInfo } from "node:net";
import {
  CrispEdgeUpscalerProvider,
  Graffiti8kJobManager,
  MagnificProvider,
  pollWithExponentialBackoff,
} from "../src/graffiti8k";
import { createAppServer } from "../src/server";
import { FirestoreLike } from "../src/handlers";

const SAMPLE_PNG_BASE64 =
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+ip1sAAAAASUVORK5CYII=";

const USER_MAGNIFIC_TEST_PROMPT =
  "Ultra-detailed 8K resolution, razor-sharp 3D graffiti letter outlines, authentic aerosol spray paint speckles, glossy wet enamel sheen, floating micro-droplets of paint, realistic concrete skatepark grit, natural skin and fabric textures on skateboarders, crisp golden-hour lighting, photorealistic clarity.";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

test("MagnificProvider submits 4x upscale with low creativity and polls with exponential backoff", async () => {
  const calls: Array<{ url: string; method: string; body?: Record<string, unknown>; headers: Record<string, string> }> = [];
  let pollCount = 0;

  const mockFetch: typeof fetch = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    const headers = (init?.headers ?? {}) as Record<string, string>;
    const body = typeof init?.body === "string" ? (JSON.parse(init.body) as Record<string, unknown>) : undefined;
    calls.push({ url, method, body, headers });

    if (method === "POST" && url.endsWith("/v1/ai/image-upscaler")) {
      return jsonResponse({ data: { task_id: "mag_task_123", status: "CREATED" } });
    }
    if (method === "GET" && url.endsWith("/v1/ai/image-upscaler/mag_task_123")) {
      pollCount += 1;
      if (pollCount === 1) {
        return jsonResponse({ data: { task_id: "mag_task_123", status: "IN_PROGRESS", generated: [] } });
      }
      return jsonResponse({
        data: {
          task_id: "mag_task_123",
          status: "COMPLETED",
          generated: ["https://cdn.magnific.test/venice-8k.png"],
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
      scaleFactor: 4,
    },
    (evt) => progressEvents.push(evt.providerStatus)
  );

  assert.equal(result.provider, "magnific");
  assert.equal(result.externalJobId, "mag_task_123");
  assert.equal(result.imageUrl, "https://cdn.magnific.test/venice-8k.png");
  assert.equal(result.scaleFactor, 4);
  assert.deepEqual(progressEvents, ["CREATED", "IN_PROGRESS", "COMPLETED"]);

  assert.equal(calls[0].headers["x-freepik-api-key"], "test-magnific-key");
  assert.equal(calls[0].body?.scale_factor, "4x");
  assert.equal(calls[0].body?.prompt, USER_MAGNIFIC_TEST_PROMPT);
  assert.equal(calls[0].body?.creativity, 1);
  assert.equal(calls[0].body?.fractality, -1);
});

test("CrispEdgeUpscalerProvider calls Replicate Clarity Upscaler 4x and resolves output", async () => {
  let submittedBody: Record<string, unknown> | undefined;
  let pollCalls = 0;

  const mockFetch: typeof fetch = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (method === "POST" && url.endsWith("/v1/predictions")) {
      submittedBody = JSON.parse(String(init?.body)) as Record<string, unknown>;
      return jsonResponse({
        id: "rep_pred_456",
        status: "starting",
        urls: { get: "https://api.replicate.com/v1/predictions/rep_pred_456" },
      });
    }
    if (method === "GET" && url.endsWith("/v1/predictions/rep_pred_456")) {
      pollCalls += 1;
      if (pollCalls === 1) {
        return jsonResponse({ id: "rep_pred_456", status: "processing" });
      }
      return jsonResponse({
        id: "rep_pred_456",
        status: "succeeded",
        output: ["https://replicate.delivery/crisp-8k.png"],
      });
    }
    throw new Error(`Unexpected fetch: ${method} ${url}`);
  };

  const provider = new CrispEdgeUpscalerProvider({
    apiToken: "test-replicate-token",
    flavor: "clarity",
    fetchImpl: mockFetch,
    polling: { initialDelayMs: 1, maxDelayMs: 4, sleepImpl: async () => {} },
  });

  const result = await provider.upscale({
    imageBase64: SAMPLE_PNG_BASE64,
    mimeType: "image/png",
    scaleFactor: 4,
  });

  assert.equal(result.provider, "crisp_edge");
  assert.equal(result.imageUrl, "https://replicate.delivery/crisp-8k.png");
  const inputObj = submittedBody?.input as Record<string, unknown>;
  assert.equal(inputObj.scale_factor, 4);
  assert.equal(inputObj.creativity, 0.2);
  assert.equal(inputObj.resemblance, 0.85);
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

test("End-to-end HTTP routes POST /api/generate-graffiti, GET /:jobId, and GET /:jobId/download", async () => {
  const mockFetch: typeof fetch = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();

    // 1. Gemini prompt enhancement
    if (url.includes("gemini-3.5-flash:generateContent")) {
      return jsonResponse({
        candidates: [
          {
            finishReason: "STOP",
            content: {
              parts: [
                {
                  text: "Photorealistic golden-hour wide-angle photograph of giant 3D interlocking wildstyle graffiti spelling VENICE painted across the weathered concrete skatepark bowl at Venice Beach, skateboarders holding spray cans...",
                },
              ],
            },
          },
        ],
      });
    }

    // 2. Gemini base image generation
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

    // 3. Magnific 4x upscale submit & poll
    if (method === "POST" && url.includes("/v1/ai/image-upscaler")) {
      return jsonResponse({ data: { task_id: "mag_e2e_789", status: "CREATED" } });
    }
    if (method === "GET" && url.includes("/v1/ai/image-upscaler/mag_e2e_789")) {
      return jsonResponse({
        data: {
          task_id: "mag_e2e_789",
          status: "COMPLETED",
          generated: ["https://cdn.magnific.test/final-8k-venice.png"],
        },
      });
    }

    // 4. Download stream fetch
    if (url === "https://cdn.magnific.test/final-8k-venice.png") {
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
    verifyIdToken: async () => "test-uid",
    playVerifier: { verify: async () => ({ valid: true, expiresAtMillis: null, orderId: "o1" }) },
    admobSsvVerifier: { verify: async () => true },
    graffiti8kManager: manager,
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const port = (server.address() as AddressInfo).port;
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // Submit job
    const postRes = await fetch(`${baseUrl}/api/generate-graffiti`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        user_prompt: "3D interlocking wildstyle graffiti on Venice Beach surrounded by skateboarders holding spray cans",
        graffiti_style: "wildstyle",
        lettering_text: "VENICE",
        aspect_ratio: "16:9",
        upscale_prompt: USER_MAGNIFIC_TEST_PROMPT,
      }),
    });
    assert.equal(postRes.status, 202);
    const created = (await postRes.json()) as { jobId: string; pollUrl: string };
    assert.ok(created.jobId.startsWith("graf8k_"));

    // Wait for background pipeline to finish
    await manager.waitForJob(created.jobId);

    // Poll job status
    const statusRes = await fetch(`${baseUrl}${created.pollUrl}`);
    assert.equal(statusRes.status, 200);
    const statusBody = (await statusRes.json()) as {
      stage: string;
      progress: number;
      enhancedPrompt?: string;
      result?: { imageUrl: string; downloadUrl: string; estimatedDimensions: { width: number; height: number } };
    };
    assert.equal(statusBody.stage, "complete");
    assert.equal(statusBody.progress, 100);
    assert.ok(statusBody.enhancedPrompt?.includes("VENICE"));
    assert.equal(statusBody.result?.imageUrl, "https://cdn.magnific.test/final-8k-venice.png");
    assert.deepEqual(statusBody.result?.estimatedDimensions, { width: 7680, height: 4320 });

    // Download 8K PNG
    const dlRes = await fetch(`${baseUrl}${statusBody.result!.downloadUrl}`);
    assert.equal(dlRes.status, 200);
    assert.equal(dlRes.headers.get("content-type"), "image/png");
    assert.ok(dlRes.headers.get("content-disposition")?.includes("attachment;"));
    const buf = Buffer.from(await dlRes.arrayBuffer());
    assert.ok(buf.byteLength > 0);
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});
