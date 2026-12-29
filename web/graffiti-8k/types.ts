export type GraffitiStyle =
  | "wildstyle"
  | "bubble"
  | "blockbuster"
  | "burner"
  | "throwup"
  | "tag";

export type GraffitiAspectRatio = "16:9" | "4:3" | "1:1" | "3:4" | "9:16";

export type UpscalerProviderName = "magnific" | "crisp_edge";

export type PipelineStage =
  | "idle"
  | "queued"
  | "enhancing_prompt"
  | "generating_base"
  | "upscaling_8k"
  | "complete"
  | "failed";

export interface GenerateGraffitiPayload {
  user_prompt: string;
  graffiti_style: GraffitiStyle;
  lettering_text?: string;
  aspect_ratio: GraffitiAspectRatio;
  upscaler_provider?: UpscalerProviderName;
}

export interface Graffiti8kResult {
  provider: UpscalerProviderName;
  imageUrl: string;
  downloadUrl: string;
  mimeType: string;
  scaleFactor: number;
  resolutionLabel: string;
  estimatedDimensions: { width: number; height: number };
}

export interface GraffitiJobResponse {
  ok: boolean;
  jobId: string;
  stage: Exclude<PipelineStage, "idle">;
  progress: number;
  stageMessage: string;
  createdAt: number;
  updatedAt: number;
  completedAt?: number;
  pollUrl?: string;
  enhancedPrompt?: string;
  baseImagePreviewUrl?: string;
  result?: Graffiti8kResult;
  error?: {
    code: string;
    message: string;
    stage?: string;
  };
}
