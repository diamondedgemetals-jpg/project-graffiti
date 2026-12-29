import { GEMINI_API_BASE_URL } from "../ai";
import {
  BaseImageResult,
  BaseImageSize,
  FetchLike,
  Graffiti8kError,
  GraffitiAspectRatio,
} from "./types";

export const DEFAULT_IMAGE_MODELS = [
  "gemini-3.1-flash-image",
  "gemini-3.1-flash-image-preview",
] as const;

export interface BaseImageGeneratorDeps {
  apiKey?: string;
  fetchImpl?: FetchLike;
  models?: readonly string[];
  baseImageSize?: BaseImageSize;
  timeoutMs?: number;
}

interface GeminiImageResponse {
  promptFeedback?: {
    blockReason?: string;
    blockReasonMessage?: string;
  };
  candidates?: Array<{
    finishReason?: string;
    content?: {
      parts?: Array<{
        thought?: boolean;
        inlineData?: { mimeType?: string; data?: string };
        inline_data?: { mime_type?: string; data?: string };
      }>;
    };
  }>;
  error?: { code?: number; message?: string };
}

const SAFETY_REASONS = new Set([
  "SAFETY",
  "IMAGE_SAFETY",
  "PROHIBITED_CONTENT",
  "BLOCKLIST",
  "SPII",
  "IMAGE_PROHIBITED_CONTENT",
]);

function resolveBaseImageSize(deps?: BaseImageGeneratorDeps): BaseImageSize {
  if (deps?.baseImageSize) return deps.baseImageSize;
  const fromEnv = process.env.GEMINI_BASE_IMAGE_SIZE?.trim().toUpperCase();
  if (fromEnv === "1K" || fromEnv === "2K" || fromEnv === "4K") {
    return fromEnv;
  }
  // 2K (~2048x1152 at 16:9) multiplied by 4x upscale reaches true 8K (~7680x4320) cleanly.
  return "2K";
}

export async function generateBaseGraffitiImage(
  enhancedPrompt: string,
  aspectRatio: GraffitiAspectRatio,
  deps?: BaseImageGeneratorDeps
): Promise<BaseImageResult> {
  const apiKey = (deps?.apiKey ?? process.env.GEMINI_API_KEY ?? "").trim();
  if (!apiKey) {
    throw new Graffiti8kError("Server GEMINI_API_KEY is not configured.", {
      statusCode: 503,
      code: "GEMINI_NOT_CONFIGURED",
      stage: "generating_base",
    });
  }

  const fetchImpl = deps?.fetchImpl ?? fetch;
  const timeoutMs = deps?.timeoutMs ?? 60_000;
  const baseSize = resolveBaseImageSize(deps);
  const configuredModel = process.env.GEMINI_IMAGE_MODEL?.trim();
  const models = deps?.models ?? (
    configuredModel
      ? [configuredModel, ...DEFAULT_IMAGE_MODELS.filter((m) => m !== configuredModel)]
      : DEFAULT_IMAGE_MODELS
  );

  let lastError: Error | null = null;

  for (const model of models) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const url = `${GEMINI_API_BASE_URL}/${encodeURIComponent(model)}:generateContent`;
      const response = await fetchImpl(url, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-goog-api-key": apiKey,
        },
        body: JSON.stringify({
          contents: [
            {
              role: "user",
              parts: [{ text: enhancedPrompt }],
            },
          ],
          generationConfig: {
            responseModalities: ["IMAGE"],
            imageConfig: {
              aspectRatio,
              imageSize: baseSize,
            },
          },
        }),
        signal: controller.signal,
      });

      const rawText = await response.text();
      let parsed: GeminiImageResponse = {};
      try {
        parsed = JSON.parse(rawText) as GeminiImageResponse;
      } catch {
        // Non-JSON response
      }

      if (!response.ok) {
        const msg = parsed.error?.message || `Gemini image HTTP ${response.status}`;
        if (response.status === 404 || response.status === 429 || response.status === 503) {
          lastError = new Error(`${model}: ${msg}`);
          continue;
        }
        throw new Graffiti8kError(`Base image generation failed: ${msg}`, {
          statusCode: response.status >= 500 ? 502 : response.status,
          code: "BASE_IMAGE_FAILED",
          stage: "generating_base",
        });
      }

      if (parsed.promptFeedback?.blockReason) {
        throw new Graffiti8kError(
          `Prompt blocked by safety filters (${parsed.promptFeedback.blockReason}). Please revise your description.`,
          {
            statusCode: 400,
            code: "SAFETY_BLOCKED",
            stage: "generating_base",
          }
        );
      }

      const candidate = parsed.candidates?.[0];
      if (candidate?.finishReason && SAFETY_REASONS.has(candidate.finishReason)) {
        throw new Graffiti8kError(
          `Image generation was blocked by safety policy (${candidate.finishReason}).`,
          {
            statusCode: 400,
            code: "SAFETY_BLOCKED",
            stage: "generating_base",
          }
        );
      }

      const parts = candidate?.content?.parts ?? [];
      for (const part of parts) {
        if (part.thought) continue;
        const data = part.inlineData?.data ?? part.inline_data?.data;
        const mimeType = part.inlineData?.mimeType ?? part.inline_data?.mime_type ?? "image/png";
        if (data && data.length > 0) {
          return {
            imageBase64: data,
            mimeType,
            dataUrl: `data:${mimeType};base64,${data}`,
            model,
            aspectRatio,
            baseSize,
          };
        }
      }

      lastError = new Error(`${model} returned no image payload`);
    } catch (err) {
      if (err instanceof Graffiti8kError) throw err;
      lastError = err instanceof Error ? err : new Error(String(err));
    } finally {
      clearTimeout(timer);
    }
  }

  throw new Graffiti8kError(
    `Base image generation failed across all Gemini models: ${lastError?.message ?? "unknown error"}`,
    {
      statusCode: 502,
      code: "BASE_IMAGE_UNAVAILABLE",
      stage: "generating_base",
      retryable: true,
      cause: lastError,
    }
  );
}
