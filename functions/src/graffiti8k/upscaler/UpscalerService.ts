import {
  FetchLike,
  Graffiti8kError,
  UPSCALER_PROVIDERS,
  UpscalerProviderName,
  UpscalerService,
} from "../types";
import { MagnificProvider, MagnificProviderOptions } from "./MagnificProvider";
import {
  CrispEdgeUpscalerProvider,
  CrispEdgeUpscalerOptions,
} from "./CrispEdgeUpscalerProvider";

export const DEFAULT_GRAFFITI_8K_UPSCALE_PROMPT =
  "ultra-detailed 8k, crisp vector-sharp graffiti outlines, authentic aerosol spray paint mist, " +
  "micro-droplet texture, realistic concrete/environmental grain, sharp lighting, zero smoothing.";

export interface PollingOptions {
  initialDelayMs?: number;
  maxDelayMs?: number;
  backoffFactor?: number;
  timeoutMs?: number;
  signal?: AbortSignal;
  sleepImpl?: (ms: number, signal?: AbortSignal) => Promise<void>;
}

export async function sleepWithAbort(ms: number, signal?: AbortSignal): Promise<void> {
  if (signal?.aborted) {
    throw new Graffiti8kError("Upscaling operation was aborted.", {
      statusCode: 499,
      code: "UPSCALE_ABORTED",
      stage: "upscaling_8k",
    });
  }
  await new Promise<void>((resolve, reject) => {
    const onAbort = () => {
      clearTimeout(timer);
      reject(
        new Graffiti8kError("Upscaling operation was aborted.", {
          statusCode: 499,
          code: "UPSCALE_ABORTED",
          stage: "upscaling_8k",
        })
      );
    };
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

export async function pollWithExponentialBackoff<T>(
  pollFn: (attempt: number) => Promise<{ done: true; value: T } | { done: false }>,
  options?: PollingOptions
): Promise<T> {
  const initialDelayMs = options?.initialDelayMs ?? 2_000;
  const maxDelayMs = options?.maxDelayMs ?? 15_000;
  const backoffFactor = options?.backoffFactor ?? 1.6;
  const timeoutMs = options?.timeoutMs ?? 240_000;
  const sleep = options?.sleepImpl ?? sleepWithAbort;

  const deadline = Date.now() + timeoutMs;
  let attempt = 0;
  let delayMs = initialDelayMs;

  while (true) {
    if (options?.signal?.aborted) {
      throw new Graffiti8kError("Upscaling polling was aborted.", {
        statusCode: 499,
        code: "UPSCALE_ABORTED",
        stage: "upscaling_8k",
      });
    }

    attempt += 1;
    const outcome = await pollFn(attempt);
    if (outcome.done) {
      return outcome.value;
    }

    const remainingMs = deadline - Date.now();
    if (remainingMs <= 0) {
      throw new Graffiti8kError(
        `8K upscaling timed out after ${Math.round(timeoutMs / 1000)}s.`,
        {
          statusCode: 504,
          code: "UPSCALE_TIMEOUT",
          stage: "upscaling_8k",
          retryable: true,
        }
      );
    }

    const waitMs = Math.min(delayMs, remainingMs);
    await sleep(waitMs, options?.signal);
    delayMs = Math.min(Math.round(delayMs * backoffFactor), maxDelayMs);
  }
}

export interface CreateUpscalerOptions {
  provider?: UpscalerProviderName;
  fetchImpl?: FetchLike;
  magnific?: MagnificProviderOptions;
  crispEdge?: CrispEdgeUpscalerOptions;
}

export function resolveUpscalerProviderName(
  override?: string
): UpscalerProviderName {
  const raw = (override ?? process.env.UPSCALER_PROVIDER ?? "magnific").trim().toLowerCase();
  if ((UPSCALER_PROVIDERS as readonly string[]).includes(raw)) {
    return raw as UpscalerProviderName;
  }
  throw new Graffiti8kError(
    `Unsupported UPSCALER_PROVIDER "${raw}". Supported values: ${UPSCALER_PROVIDERS.join(", ")}.`,
    {
      statusCode: 400,
      code: "INVALID_UPSCALER_PROVIDER",
      stage: "upscaling_8k",
    }
  );
}

export function createUpscalerService(options?: CreateUpscalerOptions): UpscalerService {
  const providerName = resolveUpscalerProviderName(options?.provider);
  if (providerName === "crisp_edge") {
    return new CrispEdgeUpscalerProvider({
      fetchImpl: options?.fetchImpl,
      ...options?.crispEdge,
    });
  }
  return new MagnificProvider({
    fetchImpl: options?.fetchImpl,
    ...options?.magnific,
  });
}
