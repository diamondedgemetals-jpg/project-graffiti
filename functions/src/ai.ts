import { MagnificProvider } from "./graffiti8k/upscaler/MagnificProvider";
import { UpscalerService } from "./graffiti8k/types";

export const GEMINI_API_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models";
export const PER_ATTEMPT_TIMEOUT_MS = 55_000;

export const STICKER_PROMPT_MAX_LEN = 4000;
export const TEXT_PROMPT_MAX_LEN = 16000;
export const SYSTEM_INSTRUCTION_MAX_LEN = 4000;

export const STICKER_ALLOWED_MODELS = [
  "gemini-3.1-flash-image",
  "gemini-3.1-flash-image-preview",
  "gemini-3.1-flash-lite-image",
] as const;

export const ALLOWED_ASPECT_RATIOS = ["1:1", "16:9", "4:3", "3:4", "9:16"] as const;
export const ALLOWED_IMAGE_SIZES = ["1K", "2K", "4K"] as const;

export const GRAFFITI_KING_4K_SYSTEM_INSTRUCTION =
  "You are Gemini Graffiti King AI, an elite custom graffiti and street-art illustrator. " +
  "Generate razor-sharp, ultra-high-resolution 4K custom graffiti artwork that faithfully follows the user's exact prompt, " +
  "including their custom background, custom environment or surface, custom color palette, custom artistic style, and custom composition. " +
  "NEVER force a default brick wall or fixed wildstyle burner style unless the user explicitly asks for one. " +
  "Render crisp clean outlines, rich depth, authentic highlights, and spell any requested word or tag cleanly, prominently, and legibly.";

export const TEXT_ALLOWED_MODELS = [
  "gemini-3.5-flash-lite",
  "gemini-3.5-flash",
  "gemini-3.1-flash-lite",
] as const;

export const DEFAULT_STICKER_MODEL = "gemini-3.1-flash-image";
export const DEFAULT_TEXT_MODEL = "gemini-3.5-flash-lite";

const SAFETY_ABORT_REASONS = new Set([
  "SAFETY",
  "IMAGE_SAFETY",
  "PROHIBITED_CONTENT",
  "BLOCKLIST",
  "SPII",
  "IMAGE_PROHIBITED_CONTENT",
  "NO_IMAGE",
]);

const RETRYABLE_HTTP_STATUSES = new Set([404, 429, 503]);

export type FetchLike = typeof fetch;

export interface AiHandlerDeps {
  fetchImpl?: FetchLike;
  apiKey?: string;
  timeoutMs?: number;
  magnificApiKey?: string;
  upscaler?: UpscalerService;
}

export interface GenerateStickerSuccess {
  ok: true;
  model: string;
  mimeType: string;
  imageBase64: string;
  upscaledBy?: "magnific";
  resolutionLabel?: string;
}

export interface GenerateTextSuccess {
  ok: true;
  model: string;
  text: string;
}

export class AiHttpError extends Error {
  constructor(
    public readonly statusCode: number,
    public readonly code: string,
    message: string
  ) {
    super(message);
  }
}

interface GeminiInlineData {
  mimeType?: string;
  mime_type?: string;
  data?: string;
}

interface GeminiPart {
  thought?: boolean;
  text?: string;
  inlineData?: GeminiInlineData;
  inline_data?: GeminiInlineData;
}

interface GeminiCandidate {
  finishReason?: string;
  content?: {
    parts?: GeminiPart[];
  };
}

interface GeminiGenerateContentResponse {
  promptFeedback?: {
    blockReason?: string;
    blockReasonMessage?: string;
  };
  candidates?: GeminiCandidate[];
  error?: {
    code?: number;
    message?: string;
    status?: string;
  };
}

function resolveApiKey(deps?: AiHandlerDeps): string {
  const raw = deps?.apiKey !== undefined ? deps.apiKey : (process.env.GEMINI_API_KEY ?? "");
  const trimmed = raw.trim();
  if (!trimmed) {
    throw new AiHttpError(503, "AI_NOT_CONFIGURED", "Server GEMINI_API_KEY is not configured.");
  }
  return trimmed;
}

function resolveFetch(deps?: AiHandlerDeps): FetchLike {
  return deps?.fetchImpl ?? fetch;
}

function resolveTimeoutMs(deps?: AiHandlerDeps): number {
  const ms = deps?.timeoutMs;
  if (typeof ms === "number" && Number.isFinite(ms) && ms > 0) {
    return ms;
  }
  return PER_ATTEMPT_TIMEOUT_MS;
}

function parseRequiredPrompt(body: Record<string, unknown>, maxLen: number): string {
  const raw = body.prompt;
  if (typeof raw !== "string") {
    throw new AiHttpError(400, "invalid-argument", "Field 'prompt' must be a string.");
  }
  const trimmed = raw.trim();
  if (!trimmed) {
    throw new AiHttpError(400, "invalid-argument", "Field 'prompt' must not be blank.");
  }
  if (trimmed.length > maxLen) {
    throw new AiHttpError(
      400,
      "invalid-argument",
      `Field 'prompt' exceeds maximum length of ${maxLen} characters.`
    );
  }
  return trimmed;
}

function parseOptionalSystemInstruction(body: Record<string, unknown>): string | undefined {
  const raw = body.systemInstruction;
  if (raw === undefined || raw === null) {
    return undefined;
  }
  if (typeof raw !== "string") {
    throw new AiHttpError(400, "invalid-argument", "Field 'systemInstruction' must be a string.");
  }
  const trimmed = raw.trim();
  if (trimmed.length > SYSTEM_INSTRUCTION_MAX_LEN) {
    throw new AiHttpError(
      400,
      "invalid-argument",
      `Field 'systemInstruction' exceeds maximum length of ${SYSTEM_INSTRUCTION_MAX_LEN} characters.`
    );
  }
  return trimmed.length > 0 ? trimmed : undefined;
}

function parseAllowlistedModel(
  body: Record<string, unknown>,
  allowedModels: readonly string[],
  defaultModel: string
): string {
  const raw = body.model;
  if (raw === undefined || raw === null) {
    return defaultModel;
  }
  if (typeof raw !== "string") {
    throw new AiHttpError(400, "invalid-argument", "Field 'model' must be a string.");
  }
  const trimmed = raw.trim();
  if (!allowedModels.includes(trimmed)) {
    throw new AiHttpError(400, "invalid-argument", `Model '${trimmed}' is not allowlisted.`);
  }
  return trimmed;
}

function parseOptionalAspectRatio(
  body: Record<string, unknown>,
  defaultRatio: (typeof ALLOWED_ASPECT_RATIOS)[number] = "1:1"
): (typeof ALLOWED_ASPECT_RATIOS)[number] {
  const raw = body.aspectRatio;
  if (raw === undefined || raw === null) {
    return defaultRatio;
  }
  if (typeof raw !== "string" || !ALLOWED_ASPECT_RATIOS.includes(raw.trim() as (typeof ALLOWED_ASPECT_RATIOS)[number])) {
    throw new AiHttpError(
      400,
      "invalid-argument",
      `Field 'aspectRatio' must be one of: ${ALLOWED_ASPECT_RATIOS.join(", ")}.`
    );
  }
  return raw.trim() as (typeof ALLOWED_ASPECT_RATIOS)[number];
}

function parseOptionalImageSize(
  body: Record<string, unknown>,
  defaultSize?: (typeof ALLOWED_IMAGE_SIZES)[number]
): (typeof ALLOWED_IMAGE_SIZES)[number] | undefined {
  const raw = body.imageSize;
  if (raw === undefined || raw === null) {
    return defaultSize;
  }
  if (typeof raw !== "string" || !ALLOWED_IMAGE_SIZES.includes(raw.trim().toUpperCase() as (typeof ALLOWED_IMAGE_SIZES)[number])) {
    throw new AiHttpError(
      400,
      "invalid-argument",
      `Field 'imageSize' must be one of: ${ALLOWED_IMAGE_SIZES.join(", ")}.`
    );
  }
  return raw.trim().toUpperCase() as (typeof ALLOWED_IMAGE_SIZES)[number];
}

function parseOptionalTemperature(body: Record<string, unknown>): number | undefined {
  const raw = body.temperature;
  if (raw === undefined || raw === null) {
    return undefined;
  }
  if (typeof raw !== "number" || !Number.isFinite(raw) || raw < 0 || raw > 2) {
    throw new AiHttpError(400, "invalid-argument", "Field 'temperature' must be a number between 0 and 2.");
  }
  return raw;
}

function buildFallbackChain(selectedModel: string, allowedModels: readonly string[]): string[] {
  return [selectedModel, ...allowedModels.filter((m) => m !== selectedModel)];
}

function isTimeoutError(err: unknown): boolean {
  if (!(err instanceof Error)) return false;
  return err.name === "TimeoutError" || err.name === "AbortError";
}

function checkSafetyBlocks(parsed: GeminiGenerateContentResponse): void {
  const blockReason = parsed.promptFeedback?.blockReason?.trim();
  if (blockReason) {
    const code = blockReason.toUpperCase();
    const msg =
      parsed.promptFeedback?.blockReasonMessage?.trim() ||
      `Prompt blocked by AI safety filter (${code}).`;
    throw new AiHttpError(422, code, msg);
  }

  const finishReason = parsed.candidates?.[0]?.finishReason?.trim().toUpperCase();
  if (finishReason && SAFETY_ABORT_REASONS.has(finishReason)) {
    throw new AiHttpError(422, finishReason, `Generation stopped by AI safety filter (${finishReason}).`);
  }
}

async function callUpstreamModel(
  fetchImpl: FetchLike,
  apiKey: string,
  model: string,
  payload: Record<string, unknown>,
  timeoutMs: number
): Promise<{ retryableError?: AiHttpError; data?: GeminiGenerateContentResponse }> {
  const url = `${GEMINI_API_BASE_URL}/${encodeURIComponent(model)}:generateContent`;

  let res: Response;
  try {
    res = await fetchImpl(url, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-goog-api-key": apiKey,
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(timeoutMs),
    });
  } catch (err) {
    if (isTimeoutError(err)) {
      return {
        retryableError: new AiHttpError(504, "TIMEOUT", `Upstream Gemini request timed out for model '${model}'.`),
      };
    }
    throw new AiHttpError(
      502,
      "UPSTREAM_NETWORK_ERROR",
      err instanceof Error ? err.message : "Upstream Gemini network failure."
    );
  }

  let parsed: GeminiGenerateContentResponse | null = null;
  const rawText = await res.text();
  if (rawText.trim()) {
    try {
      parsed = JSON.parse(rawText) as GeminiGenerateContentResponse;
    } catch {
      parsed = null;
    }
  }

  if (!res.ok) {
    const upstreamMsg = parsed?.error?.message?.trim() || `Upstream Gemini HTTP ${res.status} for '${model}'.`;
    const code = `HTTP_${res.status}`;
    if (RETRYABLE_HTTP_STATUSES.has(res.status)) {
      return {
        retryableError: new AiHttpError(res.status === 404 ? 502 : res.status, code, upstreamMsg),
      };
    }
    const statusOut = res.status === 400 ? 400 : 502;
    throw new AiHttpError(statusOut, code, upstreamMsg);
  }

  if (!parsed) {
    throw new AiHttpError(502, "INVALID_UPSTREAM_JSON", `Upstream Gemini returned invalid JSON for '${model}'.`);
  }

  checkSafetyBlocks(parsed);
  return { data: parsed };
}

async function runImageGeneration(
  body: Record<string, unknown>,
  defaultAspectRatio: (typeof ALLOWED_ASPECT_RATIOS)[number],
  defaultImageSize: (typeof ALLOWED_IMAGE_SIZES)[number] | undefined,
  defaultSystemInstruction: string | undefined,
  deps?: AiHandlerDeps
): Promise<GenerateStickerSuccess> {
  const prompt = parseRequiredPrompt(body, STICKER_PROMPT_MAX_LEN);
  const systemInstruction = parseOptionalSystemInstruction(body) ?? defaultSystemInstruction;
  const selectedModel = parseAllowlistedModel(body, STICKER_ALLOWED_MODELS, DEFAULT_STICKER_MODEL);
  const aspectRatio = parseOptionalAspectRatio(body, defaultAspectRatio);
  const imageSize = parseOptionalImageSize(body, defaultImageSize);

  const apiKey = resolveApiKey(deps);
  const fetchImpl = resolveFetch(deps);
  const timeoutMs = resolveTimeoutMs(deps);

  const imageConfig: Record<string, unknown> = { aspectRatio };
  if (imageSize) {
    imageConfig.imageSize = imageSize;
  }

  const payload: Record<string, unknown> = {
    contents: [{ role: "user", parts: [{ text: prompt }] }],
    generationConfig: {
      responseModalities: ["TEXT", "IMAGE"],
      imageConfig,
    },
  };
  if (systemInstruction) {
    payload.systemInstruction = { parts: [{ text: systemInstruction }] };
  }

  const chain = buildFallbackChain(selectedModel, STICKER_ALLOWED_MODELS);
  let lastError: AiHttpError | null = null;

  for (const model of chain) {
    const outcome = await callUpstreamModel(fetchImpl, apiKey, model, payload, timeoutMs);
    if (outcome.retryableError) {
      lastError = outcome.retryableError;
      continue;
    }

    const parts = outcome.data?.candidates?.[0]?.content?.parts ?? [];
    for (const part of parts) {
      if (part?.thought === true) continue;
      const inline = part?.inlineData ?? part?.inline_data;
      if (!inline) continue;
      const mimeType = (inline.mimeType ?? inline.mime_type ?? "").trim();
      const data = (inline.data ?? "").trim();
      if (mimeType.startsWith("image/") && data.length > 0) {
        return {
          ok: true,
          model,
          mimeType,
          imageBase64: data,
        };
      }
    }

    lastError = new AiHttpError(
      502,
      "NO_IMAGE_PART",
      `Upstream Gemini model '${model}' returned no image part.`
    );
  }

  throw lastError ?? new AiHttpError(502, "AI_UNAVAILABLE", "All image models failed.");
}

export async function generateStickerHandler(
  body: Record<string, unknown>,
  deps?: AiHandlerDeps
): Promise<GenerateStickerSuccess> {
  return runImageGeneration(body, "1:1", undefined, undefined, deps);
}

export async function generateGraffitiArtHandler(
  body: Record<string, unknown>,
  deps?: AiHandlerDeps
): Promise<GenerateStickerSuccess> {
  const baseResult = await runImageGeneration(
    body,
    "16:9",
    "4K",
    GRAFFITI_KING_4K_SYSTEM_INSTRUCTION,
    deps
  );

  const shouldUpscale = body.upscaleWithMagnific !== false;
  const magnificKey = (
    deps?.magnificApiKey ??
    process.env.MAGNIFIC_API_KEY ??
    process.env.FREEPIK_API_KEY ??
    ""
  ).trim();

  if (!shouldUpscale || (!deps?.upscaler && !magnificKey)) {
    return baseResult;
  }

  const rawTarget = typeof body.targetResolution === "string"
    ? body.targetResolution.trim().toLowerCase()
    : "4k_sharp";
  const scaleFactor: 2 | 4 = rawTarget === "8k" ? 4 : 2;
  const fetchImpl = resolveFetch(deps);

  try {
    const upscaler =
      deps?.upscaler ??
      new MagnificProvider({
        apiKey: magnificKey,
        fetchImpl,
      });

    const upscaled = await upscaler.upscale({
      imageBase64: baseResult.imageBase64,
      mimeType: baseResult.mimeType,
      scaleFactor,
    });

    if (upscaled.imageBase64 && upscaled.imageBase64.trim().length > 0) {
      return {
        ok: true,
        model: baseResult.model,
        mimeType: upscaled.mimeType || baseResult.mimeType,
        imageBase64: upscaled.imageBase64.trim(),
        upscaledBy: "magnific",
        resolutionLabel: upscaled.targetResolutionLabel,
      };
    }

    if (upscaled.imageUrl) {
      const dl = await fetchImpl(upscaled.imageUrl);
      if (dl.ok) {
        const buf = Buffer.from(await dl.arrayBuffer());
        if (buf.byteLength > 0) {
          return {
            ok: true,
            model: baseResult.model,
            mimeType: dl.headers.get("content-type") || upscaled.mimeType || baseResult.mimeType,
            imageBase64: buf.toString("base64"),
            upscaledBy: "magnific",
            resolutionLabel: upscaled.targetResolutionLabel,
          };
        }
      }
    }
  } catch (err) {
    // Graceful fallback: return the base 4K Gemini artwork if Magnific fails transiently.
    console.warn("Magnific sharpening skipped, returning 4K Gemini output:", err);
  }

  return baseResult;
}

async function runTextGeneration(
  body: Record<string, unknown>,
  deps?: AiHandlerDeps
): Promise<GenerateTextSuccess> {
  const prompt = parseRequiredPrompt(body, TEXT_PROMPT_MAX_LEN);
  const systemInstruction = parseOptionalSystemInstruction(body);
  const selectedModel = parseAllowlistedModel(body, TEXT_ALLOWED_MODELS, DEFAULT_TEXT_MODEL);
  const temperature = parseOptionalTemperature(body);

  const apiKey = resolveApiKey(deps);
  const fetchImpl = resolveFetch(deps);
  const timeoutMs = resolveTimeoutMs(deps);

  const generationConfig: Record<string, unknown> = {
    responseMimeType: "application/json",
  };
  if (temperature !== undefined) {
    generationConfig.temperature = temperature;
  }

  const payload: Record<string, unknown> = {
    contents: [{ role: "user", parts: [{ text: prompt }] }],
    generationConfig,
  };
  if (systemInstruction) {
    payload.systemInstruction = { parts: [{ text: systemInstruction }] };
  }

  const chain = buildFallbackChain(selectedModel, TEXT_ALLOWED_MODELS);
  let lastError: AiHttpError | null = null;

  for (const model of chain) {
    const outcome = await callUpstreamModel(fetchImpl, apiKey, model, payload, timeoutMs);
    if (outcome.retryableError) {
      lastError = outcome.retryableError;
      continue;
    }

    const parts = outcome.data?.candidates?.[0]?.content?.parts ?? [];
    const textChunks: string[] = [];
    for (const part of parts) {
      if (part?.thought === true) continue;
      if (typeof part?.text === "string" && part.text.length > 0) {
        textChunks.push(part.text);
      }
    }
    const text = textChunks.join("").trim();
    if (!text) {
      throw new AiHttpError(
        502,
        "EMPTY_RESPONSE",
        `Upstream Gemini model '${model}' returned empty text.`
      );
    }

    return {
      ok: true,
      model,
      text,
    };
  }

  throw lastError ?? new AiHttpError(502, "AI_UNAVAILABLE", "All text models failed.");
}

export async function generateDesignHandler(
  body: Record<string, unknown>,
  deps?: AiHandlerDeps
): Promise<GenerateTextSuccess> {
  return runTextGeneration(body, deps);
}

export async function suggestTagsHandler(
  body: Record<string, unknown>,
  deps?: AiHandlerDeps
): Promise<GenerateTextSuccess> {
  return runTextGeneration(body, deps);
}
