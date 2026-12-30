import * as assert from "node:assert/strict";
import { test } from "node:test";
import {
  AiHttpError,
  DEFAULT_STICKER_MODEL,
  DEFAULT_TEXT_MODEL,
  generateDesignHandler,
  generateGraffitiArtHandler,
  generateStickerHandler,
  suggestTagsHandler,
} from "../src/ai";

test("generateGraffitiArtHandler defaults to 4K 16:9 on gemini-3.1-flash-image and returns imageBase64", async () => {
  let capturedBody: Record<string, unknown> = {};
  const fakeFetch: typeof fetch = async (_url, init) => {
    capturedBody = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
    return new Response(
      JSON.stringify({
        candidates: [
          {
            finishReason: "STOP",
            content: {
              parts: [
                {
                  inlineData: {
                    mimeType: "image/jpeg",
                    data: "ZmFrZTRr",
                  },
                },
              ],
            },
          },
        ],
      }),
      { status: 200, headers: { "Content-Type": "application/json" } }
    );
  };

  const res = await generateGraffitiArtHandler(
    { prompt: "Custom neon chrome graffiti floating in outer space" },
    { apiKey: "test-server-key", fetchImpl: fakeFetch, magnificApiKey: "" }
  );

  assert.equal(res.ok, true);
  assert.equal(res.model, DEFAULT_STICKER_MODEL);
  assert.equal(res.mimeType, "image/jpeg");
  assert.equal(res.imageBase64, "ZmFrZTRr");
  const genCfg = capturedBody.generationConfig as { imageConfig: { aspectRatio: string; imageSize: string } };
  assert.equal(genCfg.imageConfig.aspectRatio, "16:9");
  assert.equal(genCfg.imageConfig.imageSize, "4K");
  const sysText = String(
    (capturedBody.systemInstruction as { parts: Array<{ text: string }> }).parts[0].text
  );
  assert.ok(sysText.includes("NEVER force a default brick wall"));
});

test("generateGraffitiArtHandler sharpens 4K Gemini output with Magnific AI when upscaler is configured", async () => {
  const fakeFetch: typeof fetch = async (url) => {
    if (String(url).includes("generativelanguage.googleapis.com")) {
      return new Response(
        JSON.stringify({
          candidates: [
            {
              finishReason: "STOP",
              content: {
                parts: [{ inlineData: { mimeType: "image/png", data: "YmFzZTRr" } }],
              },
            },
          ],
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }
    if (String(url) === "https://cdn.magnific.test/sharp4k.png") {
      return new Response(Buffer.from("sharp4k-bytes"), {
        status: 200,
        headers: { "Content-Type": "image/png" },
      });
    }
    throw new Error(`Unexpected URL: ${url}`);
  };

  let requestedScale = 0;
  const res = await generateGraffitiArtHandler(
    { prompt: "Custom tropical sunset graffiti", targetResolution: "4k_sharp" },
    {
      apiKey: "test-server-key",
      fetchImpl: fakeFetch,
      upscaler: {
        name: "magnific",
        async upscale(req) {
          requestedScale = req.scaleFactor ?? 0;
          return {
            provider: "magnific",
            externalJobId: "mag-1",
            imageUrl: "https://cdn.magnific.test/sharp4k.png",
            mimeType: "image/png",
            scaleFactor: requestedScale,
            targetResolutionLabel: "4K Ultra Sharp",
            estimatedDimensions: { width: 3840, height: 2160 },
          };
        },
      },
    }
  );

  assert.equal(res.ok, true);
  assert.equal(requestedScale, 2);
  assert.equal(res.upscaledBy, "magnific");
  assert.equal(res.resolutionLabel, "4K Ultra Sharp");
  assert.equal(res.imageBase64, Buffer.from("sharp4k-bytes").toString("base64"));
});

test("generateStickerHandler falls back on 404/429/503 and rejects safety blocks", async () => {
  const seenModels: string[] = [];
  const fakeFetch: typeof fetch = async (url) => {
    const s = String(url);
    seenModels.push(s);
    if (seenModels.length === 1) {
      return new Response(JSON.stringify({ error: { message: "overloaded" } }), { status: 503 });
    }
    return new Response(
      JSON.stringify({
        candidates: [
          {
            finishReason: "STOP",
            content: { parts: [{ inlineData: { mimeType: "image/png", data: "cG5nZGF0YQ==" } }] },
          },
        ],
      }),
      { status: 200 }
    );
  };

  const res = await generateStickerHandler(
    { prompt: "Cartoon spray can mascot" },
    { apiKey: "test-server-key", fetchImpl: fakeFetch }
  );
  assert.equal(res.ok, true);
  assert.equal(seenModels.length, 2);

  await assert.rejects(
    () =>
      generateStickerHandler(
        { prompt: "bad" },
        {
          apiKey: "test-server-key",
          fetchImpl: async () =>
            new Response(JSON.stringify({ promptFeedback: { blockReason: "SAFETY" } }), { status: 200 }),
        }
      ),
    (err: unknown) => err instanceof AiHttpError && err.statusCode === 422 && err.code === "SAFETY"
  );
});

test("generateDesignHandler and suggestTagsHandler use gemini-3.5-flash-lite and return JSON text", async () => {
  const fakeFetch: typeof fetch = async () =>
    new Response(
      JSON.stringify({
        candidates: [{ finishReason: "STOP", content: { parts: [{ text: "{\"tagText\":\"KING\"}" }] } }],
      }),
      { status: 200 }
    );

  const design = await generateDesignHandler(
    { prompt: "NYC subway burner" },
    { apiKey: "test-server-key", fetchImpl: fakeFetch }
  );
  assert.equal(design.ok, true);
  assert.equal(design.model, DEFAULT_TEXT_MODEL);
  assert.equal(design.text, "{\"tagText\":\"KING\"}");

  const tags = await suggestTagsHandler(
    { prompt: "Subway" },
    { apiKey: "test-server-key", fetchImpl: fakeFetch }
  );
  assert.equal(tags.ok, true);
});
