import {
  FetchLike,
  Graffiti8kError,
  UpscaleProgressEvent,
  UpscaleRequest,
  UpscaleResult,
  UpscalerService,
} from "../types";
import {
  DEFAULT_GRAFFITI_8K_UPSCALE_PROMPT,
  PollingOptions,
  pollWithExponentialBackoff,
} from "./UpscalerService";

export type CrispEdgeModelFlavor = "clarity" | "realesrgan";

export interface CrispEdgeUpscalerOptions {
  apiToken?: string;
  baseUrl?: string;
  flavor?: CrispEdgeModelFlavor;
  modelVersion?: string;
  creativity?: number;
  resemblance?: number;
  fetchImpl?: FetchLike;
  polling?: PollingOptions;
}

interface ReplicatePredictionResponse {
  id?: string;
  status?: "starting" | "processing" | "succeeded" | "failed" | "canceled";
  output?: string | string[] | null;
  error?: string | null;
  detail?: string;
  urls?: {
    get?: string;
    cancel?: string;
  };
}

// Verified Replicate model version hashes for Clarity Upscaler & Real-ESRGAN
export const CLARITY_UPSCALER_VERSION =
  "dfad41707589d68ecdccd1dfa600d55a208f9310748e44bfe35b4a6291453d5e";
export const REAL_ESRGAN_VERSION =
  "42fed1c4974146d4d2414e2be2c5277c7fcf05fcc3a73abf41610695738c1d7b";

const DEFAULT_REPLICATE_BASE_URL = "https://api.replicate.com";

export class CrispEdgeUpscalerProvider implements UpscalerService {
  public readonly name = "crisp_edge" as const;
  private readonly apiToken?: string;
  private readonly baseUrl: string;
  private readonly flavor: CrispEdgeModelFlavor;
  private readonly modelVersion?: string;
  private readonly creativity: number;
  private readonly resemblance: number;
  private readonly fetchImpl: FetchLike;
  private readonly polling?: PollingOptions;

  constructor(options?: CrispEdgeUpscalerOptions) {
    this.apiToken = options?.apiToken;
    this.baseUrl = (
      options?.baseUrl ??
      process.env.REPLICATE_API_BASE_URL ??
      DEFAULT_REPLICATE_BASE_URL
    ).replace(/\/+$/, "");
    const envFlavor = process.env.CRISP_EDGE_MODEL?.trim().toLowerCase();
    this.flavor =
      options?.flavor ??
      (envFlavor === "realesrgan" ? "realesrgan" : "clarity");
    this.modelVersion = options?.modelVersion ?? process.env.CRISP_EDGE_MODEL_VERSION?.trim();
    // Tuned for preserving razor-sharp graffiti outlines without hallucinating extra artifacts.
    this.creativity = options?.creativity ?? 0.2;
    this.resemblance = options?.resemblance ?? 0.85;
    this.fetchImpl = options?.fetchImpl ?? fetch;
    this.polling = options?.polling;
  }

  private resolveApiToken(): string {
    const token = (
      this.apiToken ??
      process.env.REPLICATE_API_TOKEN ??
      process.env.CRISP_EDGE_API_KEY ??
      ""
    ).trim();
    if (!token) {
      throw new Graffiti8kError(
        "REPLICATE_API_TOKEN is not configured for CrispEdgeUpscalerProvider. Set REPLICATE_API_TOKEN or switch UPSCALER_PROVIDER=magnific.",
        {
          statusCode: 503,
          code: "CRISP_EDGE_NOT_CONFIGURED",
          stage: "upscaling_8k",
        }
      );
    }
    return token;
  }

  private buildHeaders(token: string): Record<string, string> {
    return {
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
      Accept: "application/json",
    };
  }

  async upscale(
    request: UpscaleRequest,
    onProgress?: (event: UpscaleProgressEvent) => void
  ): Promise<UpscaleResult> {
    const token = this.resolveApiToken();
    const scaleFactor = request.scaleFactor ?? 4;
    const dataUri = `data:${request.mimeType};base64,${request.imageBase64}`;
    const prompt = request.prompt?.trim() || DEFAULT_GRAFFITI_8K_UPSCALE_PROMPT;

    const version =
      this.modelVersion ||
      (this.flavor === "realesrgan" ? REAL_ESRGAN_VERSION : CLARITY_UPSCALER_VERSION);

    const input =
      this.flavor === "realesrgan"
        ? {
            image: dataUri,
            scale: scaleFactor,
            face_enhance: false,
          }
        : {
            image: dataUri,
            prompt,
            negative_prompt:
              "(worst quality, low quality, blurry, smudged outlines, warped text, extra letters, plastic smoothing:2)",
            scale_factor: scaleFactor,
            creativity: this.creativity,
            resemblance: this.resemblance,
            dynamic: 6,
            sharpen: 1,
            handfix: "disabled",
            num_inference_steps: 18,
            output_format: "png",
            downscaling: false,
          };

    const submitUrl = `${this.baseUrl}/v1/predictions`;
    const submitRes = await this.fetchImpl(submitUrl, {
      method: "POST",
      headers: this.buildHeaders(token),
      body: JSON.stringify({
        version,
        input,
        ...(request.webhookUrl
          ? { webhook: request.webhookUrl, webhook_events_filter: ["completed"] }
          : {}),
      }),
      signal: request.signal,
    });

    const submitRaw = await submitRes.text();
    let prediction: ReplicatePredictionResponse = {};
    try {
      prediction = JSON.parse(submitRaw) as ReplicatePredictionResponse;
    } catch {
      // Non-JSON response
    }

    if (!submitRes.ok) {
      const msg = prediction.detail || prediction.error || `Replicate HTTP ${submitRes.status}`;
      throw new Graffiti8kError(`CrispEdge upscaler submission failed: ${msg}`, {
        statusCode: submitRes.status >= 500 ? 502 : submitRes.status,
        code: "CRISP_EDGE_SUBMIT_FAILED",
        stage: "upscaling_8k",
        retryable: submitRes.status === 429 || submitRes.status >= 500,
      });
    }

    const predictionId = prediction.id;
    if (!predictionId) {
      throw new Graffiti8kError("Replicate API did not return a prediction id.", {
        statusCode: 502,
        code: "CRISP_EDGE_MISSING_ID",
        stage: "upscaling_8k",
      });
    }

    const immediateUrl = extractReplicateOutputUrl(prediction.output);
    if (prediction.status === "succeeded" && immediateUrl) {
      return {
        provider: this.name,
        externalJobId: predictionId,
        imageUrl: immediateUrl,
        mimeType: "image/png",
        scaleFactor,
        targetResolutionLabel: "8K Ultra HD",
        estimatedDimensions: { width: 7680, height: 4320 },
      };
    }

    onProgress?.({
      provider: this.name,
      externalJobId: predictionId,
      providerStatus: prediction.status ?? "starting",
      progressPercent: 10,
      attempt: 0,
    });

    const pollUrl = prediction.urls?.get ?? `${this.baseUrl}/v1/predictions/${encodeURIComponent(predictionId)}`;

    return pollWithExponentialBackoff<UpscaleResult>(
      async (attempt) => {
        const pollRes = await this.fetchImpl(pollUrl, {
          method: "GET",
          headers: this.buildHeaders(token),
          signal: request.signal,
        });

        const pollRaw = await pollRes.text();
        let polled: ReplicatePredictionResponse = {};
        try {
          polled = JSON.parse(pollRaw) as ReplicatePredictionResponse;
        } catch {
          // Non-JSON response
        }

        if (!pollRes.ok) {
          if (pollRes.status === 429 || pollRes.status >= 500) {
            return { done: false };
          }
          const msg = polled.detail || polled.error || `Replicate poll HTTP ${pollRes.status}`;
          throw new Graffiti8kError(`CrispEdge polling failed: ${msg}`, {
            statusCode: 502,
            code: "CRISP_EDGE_POLL_FAILED",
            stage: "upscaling_8k",
          });
        }

        const status = polled.status ?? "processing";
        if (status === "succeeded") {
          const imageUrl = extractReplicateOutputUrl(polled.output);
          if (!imageUrl) {
            throw new Graffiti8kError("CrispEdge upscaler succeeded without an output image URL.", {
              statusCode: 502,
              code: "CRISP_EDGE_EMPTY_OUTPUT",
              stage: "upscaling_8k",
            });
          }
          onProgress?.({
            provider: this.name,
            externalJobId: predictionId,
            providerStatus: "succeeded",
            progressPercent: 100,
            attempt,
          });
          return {
            done: true,
            value: {
              provider: this.name,
              externalJobId: predictionId,
              imageUrl,
              mimeType: "image/png",
              scaleFactor,
              targetResolutionLabel: "8K Ultra HD",
              estimatedDimensions: { width: 7680, height: 4320 },
            },
          };
        }

        if (status === "failed" || status === "canceled") {
          throw new Graffiti8kError(
            `CrispEdge upscaling ${status}: ${polled.error || "upstream failure"}`,
            {
              statusCode: 502,
              code: "CRISP_EDGE_TASK_FAILED",
              stage: "upscaling_8k",
            }
          );
        }

        onProgress?.({
          provider: this.name,
          externalJobId: predictionId,
          providerStatus: status,
          progressPercent: Math.min(92, 15 + attempt * 10),
          attempt,
        });
        return { done: false };
      },
      {
        ...this.polling,
        signal: request.signal ?? this.polling?.signal,
      }
    );
  }
}

function extractReplicateOutputUrl(output: string | string[] | null | undefined): string | undefined {
  if (typeof output === "string" && output.trim()) {
    return output.trim();
  }
  if (Array.isArray(output)) {
    const first = output.find((item) => typeof item === "string" && item.trim().length > 0);
    return first?.trim();
  }
  return undefined;
}
