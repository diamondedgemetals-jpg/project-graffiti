import { useCallback, useEffect, useRef, useState } from "react";
import {
  GenerateGraffitiPayload,
  Graffiti8kResult,
  GraffitiJobResponse,
  PipelineStage,
} from "./types";

export interface UseGraffiti8kOptions {
  /** Base URL of the backend API, e.g. "" (same origin) or "https://project-graffiti-api-qolg.onrender.com" */
  apiBaseUrl?: string;
  /** Optional Firebase ID token or Bearer token if GRAFFITI_8K_REQUIRE_AUTH=true */
  authToken?: string;
  /** Poll interval in ms while waiting for the 8K upscale job (default: 2000ms) */
  pollIntervalMs?: number;
}

export interface UseGraffiti8kState {
  jobId: string | null;
  stage: PipelineStage;
  progress: number;
  stageMessage: string;
  enhancedPrompt: string | null;
  baseImagePreviewUrl: string | null;
  result: Graffiti8kResult | null;
  error: string | null;
  isGenerating: boolean;
  elapsedSeconds: number;
  generate: (payload: GenerateGraffitiPayload) => Promise<void>;
  cancel: () => void;
  reset: () => void;
  download8k: () => void;
}

export function useGraffiti8kGenerator(
  options?: UseGraffiti8kOptions
): UseGraffiti8kState {
  const apiBaseUrl = (options?.apiBaseUrl ?? "").replace(/\/+$/, "");
  const pollIntervalMs = options?.pollIntervalMs ?? 2000;

  const [jobId, setJobId] = useState<string | null>(null);
  const [stage, setStage] = useState<PipelineStage>("idle");
  const [progress, setProgress] = useState<number>(0);
  const [stageMessage, setStageMessage] = useState<string>("");
  const [enhancedPrompt, setEnhancedPrompt] = useState<string | null>(null);
  const [baseImagePreviewUrl, setBaseImagePreviewUrl] = useState<string | null>(null);
  const [result, setResult] = useState<Graffiti8kResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [elapsedSeconds, setElapsedSeconds] = useState<number>(0);

  const abortRef = useRef<AbortController | null>(null);
  const pollTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const elapsedTimerRef = useRef<ReturnType<typeof setInterval> | null>(null);

  const isGenerating =
    stage === "queued" ||
    stage === "enhancing_prompt" ||
    stage === "generating_base" ||
    stage === "upscaling_8k";

  const clearTimers = useCallback(() => {
    if (pollTimerRef.current) {
      clearTimeout(pollTimerRef.current);
      pollTimerRef.current = null;
    }
    if (elapsedTimerRef.current) {
      clearInterval(elapsedTimerRef.current);
      elapsedTimerRef.current = null;
    }
  }, []);

  const cancel = useCallback(() => {
    clearTimers();
    abortRef.current?.abort();
    abortRef.current = null;
    setStage((prev) => (prev === "complete" ? prev : "idle"));
    setStageMessage("Cancelled.");
  }, [clearTimers]);

  const reset = useCallback(() => {
    clearTimers();
    abortRef.current?.abort();
    abortRef.current = null;
    setJobId(null);
    setStage("idle");
    setProgress(0);
    setStageMessage("");
    setEnhancedPrompt(null);
    setBaseImagePreviewUrl(null);
    setResult(null);
    setError(null);
    setElapsedSeconds(0);
  }, [clearTimers]);

  useEffect(() => {
    return () => {
      clearTimers();
      abortRef.current?.abort();
    };
  }, [clearTimers]);

  const buildHeaders = useCallback((): Record<string, string> => {
    const headers: Record<string, string> = {
      "Content-Type": "application/json",
      Accept: "application/json",
    };
    if (options?.authToken) {
      headers.Authorization = `Bearer ${options.authToken}`;
    }
    return headers;
  }, [options?.authToken]);

  const pollJob = useCallback(
    async (activeJobId: string, signal: AbortSignal) => {
      try {
        const res = await fetch(
          `${apiBaseUrl}/api/generate-graffiti/${encodeURIComponent(activeJobId)}`,
          {
            method: "GET",
            headers: buildHeaders(),
            signal,
          }
        );

        const data = (await res.json()) as GraffitiJobResponse & { error?: { message?: string } | string };
        if (!res.ok) {
          const msg =
            typeof data.error === "string"
              ? data.error
              : data.error?.message || `Status check failed (HTTP ${res.status})`;
          throw new Error(msg);
        }

        setStage(data.stage);
        setProgress(data.progress);
        setStageMessage(data.stageMessage);
        if (data.enhancedPrompt) setEnhancedPrompt(data.enhancedPrompt);
        if (data.baseImagePreviewUrl) setBaseImagePreviewUrl(data.baseImagePreviewUrl);

        if (data.stage === "complete" && data.result) {
          clearTimers();
          setResult(data.result);
          return;
        }

        if (data.stage === "failed") {
          clearTimers();
          setError(data.error?.message || data.stageMessage || "8K generation failed.");
          return;
        }

        if (!signal.aborted) {
          pollTimerRef.current = setTimeout(() => {
            void pollJob(activeJobId, signal);
          }, pollIntervalMs);
        }
      } catch (err) {
        if (signal.aborted) return;
        clearTimers();
        setStage("failed");
        setError(err instanceof Error ? err.message : String(err));
      }
    },
    [apiBaseUrl, buildHeaders, clearTimers, pollIntervalMs]
  );

  const generate = useCallback(
    async (payload: GenerateGraffitiPayload) => {
      clearTimers();
      abortRef.current?.abort();

      const controller = new AbortController();
      abortRef.current = controller;

      setJobId(null);
      setStage("queued");
      setProgress(2);
      setStageMessage("Submitting 8K graffiti job...");
      setEnhancedPrompt(null);
      setBaseImagePreviewUrl(null);
      setResult(null);
      setError(null);
      setElapsedSeconds(0);

      const startedAt = Date.now();
      elapsedTimerRef.current = setInterval(() => {
        setElapsedSeconds(Math.floor((Date.now() - startedAt) / 1000));
      }, 1000);

      try {
        const res = await fetch(`${apiBaseUrl}/api/generate-graffiti`, {
          method: "POST",
          headers: buildHeaders(),
          body: JSON.stringify(payload),
          signal: controller.signal,
        });

        const data = (await res.json()) as GraffitiJobResponse & { error?: string };
        if (!res.ok) {
          throw new Error(
            typeof data.error === "string"
              ? data.error
              : data.stageMessage || `Request failed (HTTP ${res.status})`
          );
        }

        setJobId(data.jobId);
        setStage(data.stage);
        setProgress(data.progress);
        setStageMessage(data.stageMessage);

        pollTimerRef.current = setTimeout(() => {
          void pollJob(data.jobId, controller.signal);
        }, 800);
      } catch (err) {
        if (controller.signal.aborted) return;
        clearTimers();
        setStage("failed");
        setError(err instanceof Error ? err.message : String(err));
      }
    },
    [apiBaseUrl, buildHeaders, clearTimers, pollJob]
  );

  const download8k = useCallback(() => {
    if (!result) return;
    const href = result.downloadUrl.startsWith("http")
      ? result.downloadUrl
      : `${apiBaseUrl}${result.downloadUrl}`;
    const link = document.createElement("a");
    link.href = href;
    link.download = `graffiti-8k-${jobId ?? "art"}.png`;
    document.body.appendChild(link);
    link.click();
    link.remove();
  }, [apiBaseUrl, jobId, result]);

  return {
    jobId,
    stage,
    progress,
    stageMessage,
    enhancedPrompt,
    baseImagePreviewUrl,
    result,
    error,
    isGenerating,
    elapsedSeconds,
    generate,
    cancel,
    reset,
    download8k,
  };
}
