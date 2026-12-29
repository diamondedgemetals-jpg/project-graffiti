import { GEMINI_API_BASE_URL } from "../ai";
import {
  EnhancedPromptResult,
  FetchLike,
  Graffiti8kError,
  GraffitiStyle,
  NormalizedGraffitiRequest,
} from "./types";

export const DEFAULT_ENHANCER_MODELS = [
  "gemini-3.5-flash",
  "gemini-3.5-flash-lite",
  "gemini-3.1-flash-lite",
] as const;

export const GRAFFITI_PROMPT_ENHANCER_SYSTEM_INSTRUCTION =
  "You are an elite street-art director and aerosol photography prompt engineer. " +
  "Expand the user's raw graffiti scene description into a single, richly detailed, photorealistic image-generation prompt. " +
  "Always specify: " +
  "(1) authentic 3D graffiti letterform geometry matching the requested style (interlocking wildstyle arrows and bars, plump glossy bubble throw-ups, bold architectural blockbuster slabs, or full-wall burner pieces), " +
  "(2) crisp jet-black ink outlines, extruded 3D drop shadows, vibrant multi-tone aerosol gradient fills, white specular shine highlights, and electric force-field keyline halos, " +
  "(3) real physical spray-paint craft details: subtle aerosol overspray mist, fat-cap flare, fine micro-droplets, glossy vertical paint drips, and paint adhering naturally into brick mortar, weathered concrete grain, or metal rivets, " +
  "(4) cinematic natural/ambient lighting, accurate shadows, depth of field, and photorealistic environmental integration with any requested surroundings or people. " +
  "CRITICAL LETTERING RULE: If custom lettering text is provided, spell it EXACTLY character-for-character and make it the unmistakable centerpiece of the mural. " +
  "Output ONLY the final enhanced image prompt as plain prose (120 to 220 words), with no markdown, no bullet points, no quotes, and no preamble.";

const STYLE_DIRECTIVES: Record<GraffitiStyle, string> = {
  wildstyle:
    "complex interlocking 3D wildstyle letterforms with sharp directional arrows, structural connections, bent bars, layered bevels, and dynamic flow",
  bubble:
    "plump, inflated 3D bubble throw-up letters with high-gloss specular reflections, tight overlapping curves, bold dark outlines, and bouncy street energy",
  blockbuster:
    "massive, ultra-legible architectural 3D blockbuster letters with razor-sharp straight edges, heavy extruded drop blocks, and high-contrast roller-and-spray fills",
  burner:
    "full-wall masterwork graffiti burner combining intricate wildstyle geometry, multi-layered rainbow aerosol blends, chrome highlights, force-field halo, and background tags",
  throwup:
    "fast, punchy two-tone street throw-up with chunky rounded letter silhouettes, thick outlines, raw fat-cap overspray, and fresh dripping paint",
  tag:
    "expressive calligraphic handstyle aerosol tag with flared fat-cap strokes, whip-like flourishes, natural spray mist, and authentic street patina",
};

export interface PromptEnhancerDeps {
  apiKey?: string;
  fetchImpl?: FetchLike;
  models?: readonly string[];
  timeoutMs?: number;
}

interface GeminiTextResponse {
  candidates?: Array<{
    finishReason?: string;
    content?: { parts?: Array<{ text?: string; thought?: boolean }> };
  }>;
  error?: { code?: number; message?: string };
}

function buildEnhancerUserMessage(req: NormalizedGraffitiRequest): string {
  const parts = [
    `Raw scene request: ${req.userPrompt}`,
    `Graffiti style: ${req.graffitiStyle} (${STYLE_DIRECTIVES[req.graffitiStyle]})`,
    `Target framing aspect ratio: ${req.aspectRatio}`,
  ];
  if (req.letteringText) {
    parts.push(
      `Exact lettering text to paint prominently and legibly (preserve exact spelling): "${req.letteringText}"`
    );
  } else {
    parts.push(
      "No specific lettering word was forced; if the scene request mentions a word or phrase, preserve it faithfully."
    );
  }
  return parts.join("\n");
}

function resolveGeminiApiKey(deps?: PromptEnhancerDeps): string {
  const key = (deps?.apiKey ?? process.env.GEMINI_API_KEY ?? "").trim();
  if (!key) {
    throw new Graffiti8kError("Server GEMINI_API_KEY is not configured.", {
      statusCode: 503,
      code: "GEMINI_NOT_CONFIGURED",
      stage: "enhancing_prompt",
    });
  }
  return key;
}

export async function enhanceGraffitiPrompt(
  req: NormalizedGraffitiRequest,
  deps?: PromptEnhancerDeps
): Promise<EnhancedPromptResult> {
  const apiKey = resolveGeminiApiKey(deps);
  const fetchImpl = deps?.fetchImpl ?? fetch;
  const timeoutMs = deps?.timeoutMs ?? 25_000;
  const configuredModel = process.env.GEMINI_TEXT_MODEL?.trim();
  const models = deps?.models ?? (
    configuredModel
      ? [configuredModel, ...DEFAULT_ENHANCER_MODELS.filter((m) => m !== configuredModel)]
      : DEFAULT_ENHANCER_MODELS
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
          systemInstruction: {
            parts: [{ text: GRAFFITI_PROMPT_ENHANCER_SYSTEM_INSTRUCTION }],
          },
          contents: [
            {
              role: "user",
              parts: [{ text: buildEnhancerUserMessage(req) }],
            },
          ],
          generationConfig: {
            temperature: 0.7,
            maxOutputTokens: 512,
          },
        }),
        signal: controller.signal,
      });

      const rawText = await response.text();
      let parsed: GeminiTextResponse = {};
      try {
        parsed = JSON.parse(rawText) as GeminiTextResponse;
      } catch {
        // Non-JSON upstream error
      }

      if (!response.ok) {
        const msg = parsed.error?.message || `Gemini HTTP ${response.status}`;
        if (response.status === 404 || response.status === 429 || response.status === 503) {
          lastError = new Error(`${model}: ${msg}`);
          continue;
        }
        throw new Graffiti8kError(`Prompt enhancement failed: ${msg}`, {
          statusCode: response.status >= 500 ? 502 : response.status,
          code: "PROMPT_ENHANCE_FAILED",
          stage: "enhancing_prompt",
        });
      }

      const candidate = parsed.candidates?.[0];
      const text = (candidate?.content?.parts ?? [])
        .filter((p) => !p.thought && typeof p.text === "string")
        .map((p) => p.text!.trim())
        .filter(Boolean)
        .join(" ")
        .trim();

      if (!text) {
        lastError = new Error(`${model} returned empty prompt enhancement`);
        continue;
      }

      return { enhancedPrompt: text, model };
    } catch (err) {
      if (err instanceof Graffiti8kError) throw err;
      lastError = err instanceof Error ? err : new Error(String(err));
    } finally {
      clearTimeout(timer);
    }
  }

  throw new Graffiti8kError(
    `Prompt enhancement failed across all Gemini models: ${lastError?.message ?? "unknown error"}`,
    {
      statusCode: 502,
      code: "PROMPT_ENHANCE_UNAVAILABLE",
      stage: "enhancing_prompt",
      retryable: true,
      cause: lastError,
    }
  );
}
