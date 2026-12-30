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

export type MagnificUpscaleMode = "creative" | "precision_v2";

export interface MagnificProviderOptions {
  apiKey?: string;
  baseUrl?: string;
  mode?: MagnificUpscaleMode;
  creativity?: number;
  fractality?: number;
  resemblance?: number;
  hdr?: number;
  webhookUrl?: string;
  fetchImpl?: FetchLike;
  polling?: PollingOptions;
}

interface MagnificTaskResponse {
  data?: {
    task_id?: string;
    status?: string;
    generated?: string[];
  };
  task_id?: string;
  status?: string;
  generated?: string[];
  message?: string;
  error?: string;
}

const DEFAULT_FREEPIK_BASE_URL = "https://api.freepik.com";

export class MagnificProvider implements UpscalerService {
  public readonly name = "magnific" as const;
  private readonly apiKey?: string;
  private readonly baseUrl: string;
  private readonly mode: MagnificUpscaleMode;
  private readonly creativity: number;
  private readonly fractality: number;
  private readonly resemblance: number;
  private readonly hdr: number;
  private readonly defaultWebhookUrl?: string;
  private readonly fetchImpl: FetchLike;
  private readonly polling?: PollingOptions;

  constructor(options?: MagnificProviderOptions) {
    this.apiKey = options?.apiKey;
    this.baseUrl = (
      options?.baseUrl ??
      process.env.MAGNIFIC_API_BASE_URL ??
      DEFAULT_FREEPIK_BASE_URL
    ).replace(/\/+$/, "");
    const envMode = process.env.MAGNIFIC_UPSCALE_MODE?.trim().toLowerCase();
    this.mode =
      options?.mode ??
      (envMode === "creative" ? "creative" : "precision_v2");
    // Keep creativity & fractality low-to-medium so custom graffiti lettering geometry never warps.
    this.creativity = options?.creativity ?? 1;
    this.fractality = options?.fractality ?? -1;
    this.resemblance = options?.resemblance ?? 2;
    this.hdr = options?.hdr ?? 1;
    this.defaultWebhookUrl =
      options?.webhookUrl ?? (process.env.MAGNIFIC_WEBHOOK_URL?.trim() || undefined);
    this.fetchImpl = options?.fetchImpl ?? fetch;
    this.polling = options?.polling;
  }

  private resolveApiKey(): string {
    const key = (
      this.apiKey ??
      process.env.MAGNIFIC_API_KEY ??
      process.env.FREEPIK_API_KEY ??
      ""
    ).trim();
    if (!key) {
      throw new Graffiti8kError(
        "MAGNIFIC_API_KEY is not configured. Set MAGNIFIC_API_KEY in environment variables.",
        {
          statusCode: 503,
          code: "MAGNIFIC_NOT_CONFIGURED",
          stage: "upscaling_8k",
        }
      );
    }
    return key;
  }

  private getEndpointPath(): string {
    return this.mode === "precision_v2"
      ? "/v1/ai/image-upscaler-precision-v2"
      : "/v1/ai/image-upscaler";
  }

  private buildAuthHeaders(apiKey: string): Record<string, string> {
    const isMagnificDomain = this.baseUrl.includes("api.magnific.com");
    return {
      "Content-Type": "application/json",
      Accept: "application/json",
      ...(isMagnificDomain
        ? { "x-magnific-api-key": apiKey }
        : { "x-freepik-api-key": apiKey }),
    };
  }

  async upscale(
    request: UpscaleRequest,
    onProgress?: (event: UpscaleProgressEvent) => void
  ): Promise<UpscaleResult> {
    const apiKey = this.resolveApiKey();
    const scaleFactor = request.scaleFactor ?? 2;
    const resolutionLabel = scaleFactor >= 4 ? "8K Ultra HD" : "4K Ultra Sharp";
    const defaultDimensions = scaleFactor >= 4
      ? { width: 7680, height: 4320 }
      : { width: 3840, height: 2160 };
    const upscalePrompt = request.prompt?.trim() || DEFAULT_GRAFFITI_8K_UPSCALE_PROMPT;
    const webhookUrl = request.webhookUrl ?? this.defaultWebhookUrl;
    const endpoint = `${this.baseUrl}${this.getEndpointPath()}`;

    const payload: Record<string, unknown> =
      this.mode === "precision_v2"
        ? {
            image: request.imageBase64,
            scale_factor: scaleFactor,
            sharpen: 12,
            smart_grain: 8,
            ultra_detail: 35,
            flavor: "photo",
            ...(webhookUrl ? { webhook_url: webhookUrl } : {}),
          }
        : {
            image: request.imageBase64,
            scale_factor: `${scaleFactor}x`,
            optimized_for: "art_n_illustration",
            prompt: upscalePrompt,
            creativity: this.creativity,
            hdr: this.hdr,
            resemblance: this.resemblance,
            fractality: this.fractality,
            engine: "magnific_sharpy",
            ...(webhookUrl ? { webhook_url: webhookUrl } : {}),
          };

    const submitRes = await this.fetchImpl(endpoint, {
      method: "POST",
      headers: this.buildAuthHeaders(apiKey),
      body: JSON.stringify(payload),
      signal: request.signal,
    });

    const submitRaw = await submitRes.text();
    let submitParsed: MagnificTaskResponse = {};
    try {
      submitParsed = JSON.parse(submitRaw) as MagnificTaskResponse;
    } catch {
      // Non-JSON upstream error
    }

    if (!submitRes.ok) {
      const msg = submitParsed.message || submitParsed.error || `Magnific HTTP ${submitRes.status}`;
      throw new Graffiti8kError(`Magnific upscale submission failed: ${msg}`, {
        statusCode: submitRes.status >= 500 ? 502 : submitRes.status,
        code: "MAGNIFIC_SUBMIT_FAILED",
        stage: "upscaling_8k",
        retryable: submitRes.status === 429 || submitRes.status >= 500,
      });
    }

    const taskId = submitParsed.data?.task_id ?? submitParsed.task_id;
    const immediateGenerated = submitParsed.data?.generated ?? submitParsed.generated;
    if (immediateGenerated && immediateGenerated.length > 0 && immediateGenerated[0]) {
      return {
        provider: this.name,
        externalJobId: taskId ?? "magnific-sync",
        imageUrl: immediateGenerated[0],
        mimeType: "image/png",
        scaleFactor,
        targetResolutionLabel: resolutionLabel,
        estimatedDimensions: defaultDimensions,
      };
    }

    if (!taskId) {
      throw new Graffiti8kError("Magnific API did not return a task_id.", {
        statusCode: 502,
        code: "MAGNIFIC_MISSING_TASK_ID",
        stage: "upscaling_8k",
      });
    }

    onProgress?.({
      provider: this.name,
      externalJobId: taskId,
      providerStatus: submitParsed.data?.status ?? submitParsed.status ?? "CREATED",
      progressPercent: 10,
      attempt: 0,
    });

    const statusUrl = `${endpoint}/${encodeURIComponent(taskId)}`;
    return pollWithExponentialBackoff<UpscaleResult>(
      async (attempt) => {
        const pollRes = await this.fetchImpl(statusUrl, {
          method: "GET",
          headers: this.buildAuthHeaders(apiKey),
          signal: request.signal,
        });

        const pollRaw = await pollRes.text();
        let pollParsed: MagnificTaskResponse = {};
        try {
          pollParsed = JSON.parse(pollRaw) as MagnificTaskResponse;
        } catch {
          // Non-JSON response
        }

        if (!pollRes.ok) {
          if (pollRes.status === 429 || pollRes.status >= 500) {
            return { done: false };
          }
          const msg = pollParsed.message || pollParsed.error || `Magnific poll HTTP ${pollRes.status}`;
          throw new Graffiti8kError(`Magnific polling failed: ${msg}`, {
            statusCode: 502,
            code: "MAGNIFIC_POLL_FAILED",
            stage: "upscaling_8k",
          });
        }

        const status = (pollParsed.data?.status ?? pollParsed.status ?? "IN_PROGRESS").toUpperCase();
        const generated = pollParsed.data?.generated ?? pollParsed.generated ?? [];

        if (status === "COMPLETED" || status === "SUCCEEDED" || generated.length > 0) {
          const imageUrl = generated[0];
          if (!imageUrl) {
            throw new Graffiti8kError("Magnific task completed without an output image URL.", {
              statusCode: 502,
              code: "MAGNIFIC_EMPTY_OUTPUT",
              stage: "upscaling_8k",
            });
          }
          onProgress?.({
            provider: this.name,
            externalJobId: taskId,
            providerStatus: "COMPLETED",
            progressPercent: 100,
            attempt,
          });
          return {
            done: true,
            value: {
              provider: this.name,
              externalJobId: taskId,
              imageUrl,
              mimeType: "image/png",
              scaleFactor,
              targetResolutionLabel: resolutionLabel,
              estimatedDimensions: defaultDimensions,
            },
          };
        }

        if (status === "FAILED" || status === "ERROR" || status === "CANCELED") {
          throw new Graffiti8kError(
            `Magnific upscaling failed with status ${status}: ${pollParsed.message || pollParsed.error || "upstream error"}`,
            {
              statusCode: 502,
              code: "MAGNIFIC_TASK_FAILED",
              stage: "upscaling_8k",
            }
          );
        }

        onProgress?.({
          provider: this.name,
          externalJobId: taskId,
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

  handleWebhook(payload: unknown): {
    externalJobId: string;
    imageUrl?: string;
    failed?: boolean;
    error?: string;
  } | null {
    if (!payload || typeof payload !== "object") return null;
    const obj = payload as MagnificTaskResponse;
    const taskId = obj.data?.task_id ?? obj.task_id;
    if (!taskId) return null;
    const status = (obj.data?.status ?? obj.status ?? "").toUpperCase();
    const generated = obj.data?.generated ?? obj.generated ?? [];
    if (status === "FAILED" || status === "ERROR") {
      return {
        externalJobId: taskId,
        failed: true,
        error: obj.message || obj.error || "Magnific webhook reported failure",
      };
    }
    if (generated[0]) {
      return {
        externalJobId: taskId,
        imageUrl: generated[0],
      };
    }
    return { externalJobId: taskId };
  }
}
