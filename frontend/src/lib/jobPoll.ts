import { ApiError, api } from "@/lib/api";

/** Job statuses that end Studio polling loops. */
export function isTerminalJobStatus(status: string | undefined | null): boolean {
  return status === "completed" || status === "failed";
}

/**
 * Exponential backoff with symmetric jitter. Honors Retry-After when present.
 * attempt=0 → ~baseMs; each failure doubles until maxMs.
 */
export function computePollDelayMs(opts: {
  attempt: number;
  baseMs?: number;
  maxMs?: number;
  retryAfterSeconds?: number | null;
  jitterRatio?: number;
  random?: () => number;
}): number {
  const base = opts.baseMs ?? 3000;
  const max = opts.maxMs ?? 60_000;
  if (opts.retryAfterSeconds != null && opts.retryAfterSeconds > 0) {
    return Math.min(max, Math.max(base, Math.round(opts.retryAfterSeconds * 1000)));
  }
  const attempt = Math.max(0, opts.attempt);
  const exp = Math.min(max, base * 2 ** attempt);
  const rand = opts.random ?? Math.random;
  const jitterRatio = opts.jitterRatio ?? 0.25;
  const jitter = exp * jitterRatio * (rand() * 2 - 1);
  return Math.max(base, Math.round(exp + jitter));
}

/** Cloudflare managed-challenge / rate-limit HTML mistaken for an API body. */
export function isCloudflareChallengePayload(
  status: number,
  bodyText: string,
  contentType?: string | null,
): boolean {
  if (![403, 429, 503].includes(status)) return false;
  const ct = (contentType || "").toLowerCase();
  if (ct.includes("text/html")) return true;
  const t = (bodyText || "").toLowerCase();
  return (
    t.includes("just a moment") ||
    t.includes("cf-browser-verification") ||
    t.includes("cf-challenge") ||
    t.includes("attention required") ||
    (t.includes("cloudflare") && t.includes("<html"))
  );
}

/**
 * Transport / edge poll failures must never mark the Gemini (or other) generation job failed.
 * Only a terminal job status from JSON should do that.
 */
export function pollFailureShouldFailJob(err: unknown): false {
  void err;
  return false;
}

export type StudioJobSnapshot = {
  id?: string;
  status: string;
  progress?: number;
  errorMessage?: string;
  resultJson?: string;
  assetId?: string;
};

export type JobPollerOptions<T extends StudioJobSnapshot> = {
  path: string;
  token: string;
  baseMs?: number;
  maxMs?: number;
  onJob: (job: T) => void;
  /** Called for 429 / Cloudflare HTML / network errors — never treat as job failure. */
  onTransientError?: (err: ApiError) => void;
};

/**
 * Schedules GET polls with in-flight exclusion, backoff, and Retry-After.
 * Returns a stop function. Stops automatically on completed/failed.
 */
export function startJobPoller<T extends StudioJobSnapshot>(
  options: JobPollerOptions<T>,
): () => void {
  let stopped = false;
  let inFlight = false;
  let attempt = 0;
  let timer: ReturnType<typeof setTimeout> | null = null;

  const clearTimer = () => {
    if (timer != null) {
      clearTimeout(timer);
      timer = null;
    }
  };

  const stop = () => {
    stopped = true;
    clearTimer();
  };

  const schedule = (ms: number) => {
    if (stopped) return;
    clearTimer();
    timer = setTimeout(() => {
      void tick();
    }, ms);
  };

  const tick = async () => {
    if (stopped) return;
    if (inFlight) {
      schedule(400);
      return;
    }
    inFlight = true;
    try {
      const job = await api<T>(options.path, { token: options.token, timeoutMs: 45_000 });
      if (stopped) return;
      attempt = 0;
      options.onJob(job);
      if (isTerminalJobStatus(job.status)) {
        stop();
        return;
      }
      schedule(
        computePollDelayMs({
          attempt: 0,
          baseMs: options.baseMs,
          maxMs: options.maxMs,
        }),
      );
    } catch (e) {
      if (stopped) return;
      const err =
        e instanceof ApiError
          ? e
          : new ApiError(0, "Poll failed", e instanceof Error ? e.message : "Poll failed");
      // Explicit: do not fail the underlying generation job for edge/transport errors.
      void pollFailureShouldFailJob(err);
      options.onTransientError?.(err);
      attempt += 1;
      schedule(
        computePollDelayMs({
          attempt,
          baseMs: options.baseMs,
          maxMs: options.maxMs,
          retryAfterSeconds: err.retryAfterSeconds,
        }),
      );
    } finally {
      inFlight = false;
    }
  };

  schedule(0);
  return stop;
}
