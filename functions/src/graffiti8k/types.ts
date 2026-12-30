export const GRAFFITI_STYLES = [
  "custom",
  "wildstyle",
  "bubble",
  "blockbuster",
  "burner",
  "throwup",
  "tag",
] as const;

export type GraffitiStyle = (typeof GRAFFITI_STYLES)[number];

export const GRAFFITI_ASPECT_RATIOS = [
  "16:9",
  "4:3",
  "1:1",
  "3:4",
  "9:16",
] as const;

export type GraffitiAspectRatio = (typeof GRAFFITI_ASPECT_RATIOS)[number];

export const BASE_IMAGE_SIZES = ["1K", "2K", "4K"] as const;
export type BaseImageSize = (typeof BASE_IMAGE_SIZES)[number];

export const UPSCALER_PROVIDERS = ["magnific"] as const;
export type UpscalerProviderName = (typeof UPSCALER_PROVIDERS)[number];

export const TARGET_RESOLUTIONS = ["4k_sharp", "8k"] as const;
export type TargetResolution = (typeof TARGET_RESOLUTIONS)[number];

export type PipelineStage =
  | "queued"
  | "enhancing_prompt"
  | "generating_base"
  | "upscaling_8k"
  | "complete"
  | "failed";

export interface GenerateGraffitiRequest {
  user_prompt: string;
  graffiti_style?: GraffitiStyle;
  lettering_text?: string;
  aspect_ratio?: GraffitiAspectRatio;
  target_resolution?: TargetResolution;
  upscaler_provider?: UpscalerProviderName;
  upscale_prompt?: string;
}

export interface NormalizedGraffitiRequest {
  userPrompt: string;
  graffitiStyle: GraffitiStyle;
  letteringText?: string;
  aspectRatio: GraffitiAspectRatio;
  targetResolution: TargetResolution;
  upscalerProvider?: UpscalerProviderName;
  upscalePrompt?: string;
}

export interface EnhancedPromptResult {
  enhancedPrompt: string;
  model: string;
}

export interface BaseImageResult {
  imageBase64: string;
  mimeType: string;
  dataUrl: string;
  model: string;
  aspectRatio: GraffitiAspectRatio;
  baseSize: BaseImageSize;
}

export interface UpscaleRequest {
  imageBase64: string;
  mimeType: string;
  prompt?: string;
  scaleFactor?: 2 | 4;
  webhookUrl?: string;
  signal?: AbortSignal;
}

export interface UpscaleProgressEvent {
  provider: UpscalerProviderName;
  externalJobId?: string;
  providerStatus: string;
  progressPercent: number;
  attempt: number;
}

export interface UpscaleResult {
  provider: UpscalerProviderName;
  externalJobId: string;
  imageUrl?: string;
  imageBase64?: string;
  mimeType: string;
  scaleFactor: number;
  targetResolutionLabel: string;
  estimatedDimensions: { width: number; height: number };
}

export interface UpscalerService {
  readonly name: UpscalerProviderName;
  upscale(
    request: UpscaleRequest,
    onProgress?: (event: UpscaleProgressEvent) => void
  ): Promise<UpscaleResult>;
  handleWebhook?(payload: unknown): { externalJobId: string; imageUrl?: string; failed?: boolean; error?: string } | null;
}

export type FetchLike = typeof fetch;

export interface Graffiti8kErrorOptions {
  statusCode: number;
  code: string;
  stage?: PipelineStage;
  retryable?: boolean;
  cause?: unknown;
}

export class Graffiti8kError extends Error {
  public readonly statusCode: number;
  public readonly code: string;
  public readonly stage?: PipelineStage;
  public readonly retryable: boolean;

  constructor(message: string, options: Graffiti8kErrorOptions) {
    super(message);
    this.name = "Graffiti8kError";
    this.statusCode = options.statusCode;
    this.code = options.code;
    this.stage = options.stage;
    this.retryable = options.retryable ?? false;
    if (options.cause !== undefined) {
      (this as Error & { cause?: unknown }).cause = options.cause;
    }
  }
}

export interface GraffitiJobRecord {
  jobId: string;
  request: NormalizedGraffitiRequest;
  stage: PipelineStage;
  progress: number;
  stageMessage: string;
  createdAt: number;
  updatedAt: number;
  completedAt?: number;
  enhancedPrompt?: string;
  promptModel?: string;
  baseImage?: {
    mimeType: string;
    dataUrl: string;
    model: string;
    aspectRatio: GraffitiAspectRatio;
    baseSize: BaseImageSize;
  };
  upscale?: {
    provider: UpscalerProviderName;
    externalJobId?: string;
    providerStatus?: string;
    imageUrl?: string;
    imageBase64?: string;
    mimeType: string;
    scaleFactor: number;
    targetResolutionLabel: string;
    estimatedDimensions: { width: number; height: number };
  };
  error?: {
    code: string;
    message: string;
    stage?: PipelineStage;
  };
}

export interface GraffitiJobPublicView {
  ok: true;
  jobId: string;
  stage: PipelineStage;
  progress: number;
  stageMessage: string;
  createdAt: number;
  updatedAt: number;
  completedAt?: number;
  request: {
    user_prompt: string;
    graffiti_style: GraffitiStyle;
    lettering_text?: string;
    aspect_ratio: GraffitiAspectRatio;
  };
  enhancedPrompt?: string;
  baseImagePreviewUrl?: string;
  result?: {
    provider: UpscalerProviderName;
    imageUrl: string;
    downloadUrl: string;
    mimeType: string;
    scaleFactor: number;
    resolutionLabel: string;
    estimatedDimensions: { width: number; height: number };
  };
  error?: {
    code: string;
    message: string;
    stage?: PipelineStage;
  };
}

export function estimate4kDimensions(aspectRatio: GraffitiAspectRatio): { width: number; height: number } {
  switch (aspectRatio) {
    case "16:9":
      return { width: 3840, height: 2160 };
    case "4:3":
      return { width: 3840, height: 2880 };
    case "1:1":
      return { width: 3072, height: 3072 };
    case "3:4":
      return { width: 2880, height: 3840 };
    case "9:16":
      return { width: 2160, height: 3840 };
  }
}

export function estimate8kDimensions(aspectRatio: GraffitiAspectRatio): { width: number; height: number } {
  switch (aspectRatio) {
    case "16:9":
      return { width: 7680, height: 4320 };
    case "4:3":
      return { width: 7680, height: 5760 };
    case "1:1":
      return { width: 6144, height: 6144 };
    case "3:4":
      return { width: 5760, height: 7680 };
    case "9:16":
      return { width: 4320, height: 7680 };
  }
}

export function estimateTargetDimensions(
  aspectRatio: GraffitiAspectRatio,
  targetResolution: TargetResolution = "4k_sharp"
): { width: number; height: number } {
  return targetResolution === "8k"
    ? estimate8kDimensions(aspectRatio)
    : estimate4kDimensions(aspectRatio);
}
