import * as crypto from "node:crypto";
import { enhanceGraffitiPrompt, PromptEnhancerDeps } from "./promptEnhancer";
import { generateBaseGraffitiImage, BaseImageGeneratorDeps } from "./baseImageGenerator";
import {
  DEFAULT_GRAFFITI_8K_UPSCALE_PROMPT,
  createUpscalerService,
} from "./upscaler/UpscalerService";
import {
  FetchLike,
  GRAFFITI_ASPECT_RATIOS,
  GRAFFITI_STYLES,
  GenerateGraffitiRequest,
  Graffiti8kError,
  GraffitiAspectRatio,
  GraffitiJobPublicView,
  GraffitiJobRecord,
  GraffitiStyle,
  NormalizedGraffitiRequest,
  TARGET_RESOLUTIONS,
  TargetResolution,
  UPSCALER_PROVIDERS,
  UpscalerProviderName,
  UpscalerService,
  estimateTargetDimensions,
} from "./types";

const MAX_USER_PROMPT_LEN = 1200;
const MAX_LETTERING_LEN = 48;
const DEFAULT_JOB_TTL_MS = 60 * 60 * 1000; // 1 hour
const MAX_STORED_JOBS = 100;

export interface Graffiti8kManagerDeps {
  fetchImpl?: FetchLike;
  promptEnhancerDeps?: PromptEnhancerDeps;
  baseImageDeps?: BaseImageGeneratorDeps;
  upscalerFactory?: (provider?: UpscalerProviderName) => UpscalerService;
  jobTtlMs?: number;
  now?: () => number;
}

export function validateGenerateGraffitiRequest(raw: unknown): NormalizedGraffitiRequest {
  if (!raw || typeof raw !== "object") {
    throw new Graffiti8kError("Request body must be a JSON object.", {
      statusCode: 400,
      code: "INVALID_REQUEST",
    });
  }

  const body = raw as Partial<GenerateGraffitiRequest>;
  const userPrompt = typeof body.user_prompt === "string" ? body.user_prompt.trim() : "";
  if (!userPrompt) {
    throw new Graffiti8kError("user_prompt is required.", {
      statusCode: 400,
      code: "MISSING_PROMPT",
    });
  }
  if (userPrompt.length > MAX_USER_PROMPT_LEN) {
    throw new Graffiti8kError(`user_prompt exceeds maximum length of ${MAX_USER_PROMPT_LEN} characters.`, {
      statusCode: 400,
      code: "PROMPT_TOO_LONG",
    });
  }

  const rawStyle = typeof body.graffiti_style === "string" && body.graffiti_style.trim()
    ? body.graffiti_style.trim().toLowerCase()
    : "custom";
  if (!(GRAFFITI_STYLES as readonly string[]).includes(rawStyle)) {
    throw new Graffiti8kError(
      `Invalid graffiti_style "${rawStyle}". Allowed: ${GRAFFITI_STYLES.join(", ")}.`,
      { statusCode: 400, code: "INVALID_STYLE" }
    );
  }

  const rawAspect = typeof body.aspect_ratio === "string" && body.aspect_ratio.trim()
    ? body.aspect_ratio.trim()
    : "16:9";
  if (!(GRAFFITI_ASPECT_RATIOS as readonly string[]).includes(rawAspect)) {
    throw new Graffiti8kError(
      `Invalid aspect_ratio "${rawAspect}". Allowed: ${GRAFFITI_ASPECT_RATIOS.join(", ")}.`,
      { statusCode: 400, code: "INVALID_ASPECT_RATIO" }
    );
  }

  const rawTargetRes = typeof body.target_resolution === "string" && body.target_resolution.trim()
    ? body.target_resolution.trim().toLowerCase()
    : "4k_sharp";
  if (!(TARGET_RESOLUTIONS as readonly string[]).includes(rawTargetRes)) {
    throw new Graffiti8kError(
      `Invalid target_resolution "${rawTargetRes}". Allowed: ${TARGET_RESOLUTIONS.join(", ")}.`,
      { statusCode: 400, code: "INVALID_TARGET_RESOLUTION" }
    );
  }

  let letteringText: string | undefined;
  if (typeof body.lettering_text === "string" && body.lettering_text.trim()) {
    letteringText = body.lettering_text.trim();
    if (letteringText.length > MAX_LETTERING_LEN) {
      throw new Graffiti8kError(`lettering_text exceeds maximum length of ${MAX_LETTERING_LEN} characters.`, {
        statusCode: 400,
        code: "LETTERING_TOO_LONG",
      });
    }
  }

  let upscalerProvider: UpscalerProviderName | undefined;
  if (typeof body.upscaler_provider === "string" && body.upscaler_provider.trim()) {
    const candidate = body.upscaler_provider.trim().toLowerCase();
    if (!(UPSCALER_PROVIDERS as readonly string[]).includes(candidate)) {
      throw new Graffiti8kError(
        `Invalid upscaler_provider "${candidate}". Allowed: ${UPSCALER_PROVIDERS.join(", ")}.`,
        { statusCode: 400, code: "INVALID_UPSCALER_PROVIDER" }
      );
    }
    upscalerProvider = candidate as UpscalerProviderName;
  }

  const upscalePrompt =
    typeof body.upscale_prompt === "string" && body.upscale_prompt.trim()
      ? body.upscale_prompt.trim().slice(0, MAX_USER_PROMPT_LEN)
      : undefined;

  return {
    userPrompt,
    graffitiStyle: rawStyle as GraffitiStyle,
    letteringText,
    aspectRatio: rawAspect as GraffitiAspectRatio,
    targetResolution: rawTargetRes as TargetResolution,
    upscalerProvider,
    upscalePrompt,
  };
}

export class Graffiti8kJobManager {
  private readonly jobs = new Map<string, GraffitiJobRecord>();
  private readonly runningPromises = new Map<string, Promise<void>>();
  private readonly deps: Graffiti8kManagerDeps;
  private readonly jobTtlMs: number;
  private readonly now: () => number;

  constructor(deps?: Graffiti8kManagerDeps) {
    this.deps = deps ?? {};
    this.jobTtlMs = deps?.jobTtlMs ?? DEFAULT_JOB_TTL_MS;
    this.now = deps?.now ?? Date.now;
  }

  private pruneExpired(): void {
    const cutoff = this.now() - this.jobTtlMs;
    for (const [id, job] of this.jobs.entries()) {
      if (job.updatedAt < cutoff && (job.stage === "complete" || job.stage === "failed")) {
        this.jobs.delete(id);
      }
    }
    if (this.jobs.size > MAX_STORED_JOBS) {
      const oldest = [...this.jobs.values()]
        .filter((j) => j.stage === "complete" || j.stage === "failed")
        .sort((a, b) => a.updatedAt - b.updatedAt);
      for (const item of oldest) {
        if (this.jobs.size <= MAX_STORED_JOBS) break;
        this.jobs.delete(item.jobId);
      }
    }
  }

  startJob(rawBody: unknown): GraffitiJobPublicView {
    this.pruneExpired();
    const request = validateGenerateGraffitiRequest(rawBody);
    const jobId = `graf8k_${crypto.randomBytes(8).toString("hex")}`;
    const ts = this.now();

    const record: GraffitiJobRecord = {
      jobId,
      request,
      stage: "queued",
      progress: 0,
      stageMessage: "Queued for 8K graffiti pipeline...",
      createdAt: ts,
      updatedAt: ts,
    };
    this.jobs.set(jobId, record);

    const runPromise = this.executePipeline(record).finally(() => {
      this.runningPromises.delete(jobId);
    });
    this.runningPromises.set(jobId, runPromise);

    return this.toPublicView(record);
  }

  getJob(jobId: string): GraffitiJobPublicView {
    const record = this.jobs.get(jobId);
    if (!record) {
      throw new Graffiti8kError(`Graffiti generation job "${jobId}" was not found.`, {
        statusCode: 404,
        code: "JOB_NOT_FOUND",
      });
    }
    return this.toPublicView(record);
  }

  async waitForJob(jobId: string): Promise<GraffitiJobPublicView> {
    const pending = this.runningPromises.get(jobId);
    if (pending) {
      await pending;
    }
    return this.getJob(jobId);
  }

  async getDownloadableImage(jobId: string): Promise<{
    buffer: Buffer;
    mimeType: string;
    filename: string;
  }> {
    const record = this.jobs.get(jobId);
    if (!record) {
      throw new Graffiti8kError(`Graffiti generation job "${jobId}" was not found.`, {
        statusCode: 404,
        code: "JOB_NOT_FOUND",
      });
    }
    if (record.stage !== "complete" || !record.upscale) {
      throw new Graffiti8kError(
        `Job "${jobId}" is not complete yet (current stage: ${record.stage}).`,
        {
          statusCode: 409,
          code: "JOB_NOT_READY",
          stage: record.stage,
        }
      );
    }

    const mimeType = record.upscale.mimeType || "image/png";
    const ext = mimeType.includes("jpeg") || mimeType.includes("jpg") ? "jpg" : "png";
    const filename = `graffiti-8k-${record.jobId}.${ext}`;

    if (record.upscale.imageBase64) {
      return {
        buffer: Buffer.from(record.upscale.imageBase64, "base64"),
        mimeType,
        filename,
      };
    }

    if (record.upscale.imageUrl) {
      const fetchImpl = this.deps.fetchImpl ?? fetch;
      const upstream = await fetchImpl(record.upscale.imageUrl);
      if (!upstream.ok) {
        throw new Graffiti8kError(
          `Failed to download upscaled 8K image from provider (HTTP ${upstream.status}).`,
          {
            statusCode: 502,
            code: "DOWNLOAD_FETCH_FAILED",
            stage: "complete",
          }
        );
      }
      const arrayBuf = await upstream.arrayBuffer();
      const contentType = upstream.headers.get("content-type") || mimeType;
      return {
        buffer: Buffer.from(arrayBuf),
        mimeType: contentType,
        filename,
      };
    }

    throw new Graffiti8kError("Completed job has no downloadable image payload.", {
      statusCode: 500,
      code: "MISSING_IMAGE_PAYLOAD",
      stage: "complete",
    });
  }

  receiveMagnificWebhook(payload: unknown): { matched: boolean; jobId?: string } {
    const upscaler = this.deps.upscalerFactory
      ? this.deps.upscalerFactory("magnific")
      : createUpscalerService({ provider: "magnific", fetchImpl: this.deps.fetchImpl });
    const parsed = upscaler.handleWebhook?.(payload);
    if (!parsed?.externalJobId) {
      return { matched: false };
    }
    for (const record of this.jobs.values()) {
      if (record.upscale?.externalJobId === parsed.externalJobId) {
        if (parsed.failed) {
          this.failRecord(record, "MAGNIFIC_WEBHOOK_FAILED", parsed.error || "Magnific failed", "upscaling_8k");
        } else if (parsed.imageUrl) {
          record.upscale.imageUrl = parsed.imageUrl;
          record.upscale.providerStatus = "COMPLETED";
          record.stage = "complete";
          record.progress = 100;
          record.stageMessage = "8K graffiti masterpiece ready.";
          record.completedAt = this.now();
          record.updatedAt = record.completedAt;
        }
        return { matched: true, jobId: record.jobId };
      }
    }
    return { matched: false };
  }

  private async executePipeline(record: GraffitiJobRecord): Promise<void> {
    try {
      // Stage 1: Prompt Enhancement Layer (Gemini LLM)
      record.stage = "enhancing_prompt";
      record.progress = 15;
      record.stageMessage = "Enhancing graffiti scene art direction with Gemini...";
      record.updatedAt = this.now();

      const enhanced = await enhanceGraffitiPrompt(record.request, {
        fetchImpl: this.deps.fetchImpl,
        ...this.deps.promptEnhancerDeps,
      });
      record.enhancedPrompt = enhanced.enhancedPrompt;
      record.promptModel = enhanced.model;
      record.progress = 32;
      record.updatedAt = this.now();

      // Stage 2: Base Image Generation (Gemini Image Generation)
      record.stage = "generating_base";
      record.progress = 45;
      record.stageMessage = `Rendering high-resolution ${record.request.aspectRatio} base mural...`;
      record.updatedAt = this.now();

      const base = await generateBaseGraffitiImage(
        enhanced.enhancedPrompt,
        record.request.aspectRatio,
        {
          fetchImpl: this.deps.fetchImpl,
          ...this.deps.baseImageDeps,
        }
      );
      record.baseImage = {
        mimeType: base.mimeType,
        dataUrl: base.dataUrl,
        model: base.model,
        aspectRatio: base.aspectRatio,
        baseSize: base.baseSize,
      };
      record.progress = 65;
      record.updatedAt = this.now();

      // Stage 3: Magnific AI Upscaling / Sharpening Layer (4K Ultra Sharp or 8K Ultra HD)
      const upscaler = this.deps.upscalerFactory
        ? this.deps.upscalerFactory(record.request.upscalerProvider)
        : createUpscalerService({
            provider: record.request.upscalerProvider,
            fetchImpl: this.deps.fetchImpl,
          });

      const scaleFactor: 2 | 4 = record.request.targetResolution === "8k" ? 4 : 2;
      const targetLabel = scaleFactor === 4 ? "8K Ultra HD" : "4K Ultra Sharp";
      const targetDims = estimateTargetDimensions(
        record.request.aspectRatio,
        record.request.targetResolution
      );

      record.stage = "upscaling_8k";
      record.progress = 70;
      record.stageMessage = `Sharpening & upscaling ${scaleFactor}x to ${targetLabel} via Magnific AI...`;
      record.updatedAt = this.now();

      const upscaled = await upscaler.upscale(
        {
          imageBase64: base.imageBase64,
          mimeType: base.mimeType,
          prompt: record.request.upscalePrompt ?? DEFAULT_GRAFFITI_8K_UPSCALE_PROMPT,
          scaleFactor,
        },
        (evt) => {
          record.upscale = {
            provider: evt.provider,
            externalJobId: evt.externalJobId,
            providerStatus: evt.providerStatus,
            mimeType: "image/png",
            scaleFactor,
            targetResolutionLabel: targetLabel,
            estimatedDimensions: targetDims,
          };
          // Map upscaler 0..100 into overall job progress 70..98
          record.progress = Math.min(98, 70 + Math.round(evt.progressPercent * 0.28));
          record.stageMessage = `Magnific AI ${scaleFactor}x (${evt.providerStatus})...`;
          record.updatedAt = this.now();
        }
      );

      record.upscale = {
        provider: upscaled.provider,
        externalJobId: upscaled.externalJobId,
        providerStatus: "COMPLETED",
        imageUrl: upscaled.imageUrl,
        imageBase64: upscaled.imageBase64,
        mimeType: upscaled.mimeType,
        scaleFactor: upscaled.scaleFactor,
        targetResolutionLabel: upscaled.targetResolutionLabel,
        estimatedDimensions: targetDims,
      };
      record.stage = "complete";
      record.progress = 100;
      record.stageMessage = `${targetLabel} custom graffiti ready.`;
      record.completedAt = this.now();
      record.updatedAt = record.completedAt;
    } catch (err) {
      if (err instanceof Graffiti8kError) {
        this.failRecord(record, err.code, err.message, err.stage ?? record.stage);
      } else {
        const message = err instanceof Error ? err.message : String(err);
        this.failRecord(record, "PIPELINE_FAILED", message, record.stage);
      }
    }
  }

  private failRecord(
    record: GraffitiJobRecord,
    code: string,
    message: string,
    stage: GraffitiJobRecord["stage"]
  ): void {
    record.stage = "failed";
    record.stageMessage = message;
    record.error = { code, message, stage };
    record.updatedAt = this.now();
  }

  private toPublicView(record: GraffitiJobRecord): GraffitiJobPublicView {
    const view: GraffitiJobPublicView = {
      ok: true,
      jobId: record.jobId,
      stage: record.stage,
      progress: record.progress,
      stageMessage: record.stageMessage,
      createdAt: record.createdAt,
      updatedAt: record.updatedAt,
      completedAt: record.completedAt,
      request: {
        user_prompt: record.request.userPrompt,
        graffiti_style: record.request.graffitiStyle,
        ...(record.request.letteringText ? { lettering_text: record.request.letteringText } : {}),
        aspect_ratio: record.request.aspectRatio,
      },
      ...(record.enhancedPrompt ? { enhancedPrompt: record.enhancedPrompt } : {}),
      ...(record.baseImage ? { baseImagePreviewUrl: record.baseImage.dataUrl } : {}),
      ...(record.error ? { error: record.error } : {}),
    };

    if (record.stage === "complete" && record.upscale) {
      const imageUrl =
        record.upscale.imageUrl ??
        (record.upscale.imageBase64
          ? `data:${record.upscale.mimeType};base64,${record.upscale.imageBase64}`
          : "");
      view.result = {
        provider: record.upscale.provider,
        imageUrl,
        downloadUrl: `/api/generate-graffiti/${encodeURIComponent(record.jobId)}/download`,
        mimeType: record.upscale.mimeType,
        scaleFactor: record.upscale.scaleFactor,
        resolutionLabel: record.upscale.targetResolutionLabel,
        estimatedDimensions: record.upscale.estimatedDimensions,
      };
    }

    return view;
  }
}
