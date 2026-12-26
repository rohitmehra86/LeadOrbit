// Prefer same-origin /api-proxy (Next rewrite → Spring) so deployed UI
// works without updating Render CORS. Override with absolute URL when needed.
const API_BASE =
  process.env.NEXT_PUBLIC_API_BASE_URL?.replace(/\/$/, "") || "/api-proxy";

// Render free + Supabase pooler often needs a cold JDBC connect (~15–20s).
// Keep this above Hikari connectionTimeout so login does not abort as "unreachable".
const DEFAULT_TIMEOUT_MS = 45000;

export class ApiError extends Error {
  status: number;
  title: string;
  /** Full problem body, for endpoints that add fields (e.g. launch `fix` / `technical`). */
  body: Record<string, unknown>;
  /** Parsed from Retry-After (seconds) when the edge/origin rate-limits. */
  retryAfterSeconds: number | null;
  /** True when the body looks like a Cloudflare HTML challenge, not JSON. */
  cloudflareChallenge: boolean;

  constructor(
    status: number,
    title: string,
    detail: string,
    body: Record<string, unknown> = {},
    meta: { retryAfterSeconds?: number | null; cloudflareChallenge?: boolean } = {},
  ) {
    super(detail);
    this.status = status;
    this.title = title;
    this.body = body;
    this.retryAfterSeconds = meta.retryAfterSeconds ?? null;
    this.cloudflareChallenge = Boolean(meta.cloudflareChallenge);
  }
}

type RequestOptions = {
  method?: string;
  token?: string | null;
  body?: unknown;
  formData?: FormData;
  timeoutMs?: number;
};

function parseRetryAfterSeconds(header: string | null): number | null {
  if (!header) return null;
  const trimmed = header.trim();
  if (/^\d+$/.test(trimmed)) {
    const n = Number(trimmed);
    return Number.isFinite(n) && n >= 0 ? n : null;
  }
  const when = Date.parse(trimmed);
  if (!Number.isFinite(when)) return null;
  return Math.max(0, Math.ceil((when - Date.now()) / 1000));
}

function looksLikeCloudflareHtml(status: number, text: string, contentType: string | null): boolean {
  if (![403, 429, 503].includes(status)) return false;
  const ct = (contentType || "").toLowerCase();
  if (ct.includes("text/html")) return true;
  const t = (text || "").toLowerCase();
  return (
    t.includes("just a moment") ||
    t.includes("cf-browser-verification") ||
    t.includes("cf-challenge") ||
    (t.includes("cloudflare") && t.includes("<html"))
  );
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = {};
  if (options.token) {
    headers.Authorization = `Bearer ${options.token}`;
  }
  let body: BodyInit | undefined;
  if (options.formData) {
    body = options.formData;
  } else if (options.body !== undefined) {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify(options.body);
  }

  const timeoutMs = options.timeoutMs ?? DEFAULT_TIMEOUT_MS;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);

  let res: Response;
  try {
    res = await fetch(`${API_BASE}${path}`, {
      method: options.method || "GET",
      headers,
      body,
      credentials: "same-origin",
      cache: "no-store",
      signal: controller.signal,
    });
  } catch (err) {
    if (err instanceof DOMException && err.name === "AbortError") {
      throw new ApiError(
        408,
        "Timeout",
        "API request timed out — the server or database may still be waking up. Wait a few seconds and try again.",
      );
    }
    throw new ApiError(0, "Network error", "Could not reach the API. Check API_PROXY_TARGET / backend.");
  } finally {
    clearTimeout(timer);
  }

  const text = await res.text();
  const contentType = res.headers.get("content-type");
  const retryAfterSeconds = parseRetryAfterSeconds(res.headers.get("retry-after"));
  const cloudflareChallenge = looksLikeCloudflareHtml(res.status, text, contentType);

  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = { detail: text };
    }
  }

  if (!res.ok) {
    const obj = (data || {}) as { title?: string; detail?: string; message?: string };
    const detail = cloudflareChallenge
      ? "Edge protection challenged this request (HTTP " +
        res.status +
        "). Studio will retry with backoff — the generation job is not failed."
      : obj.detail || obj.message || res.statusText;
    throw new ApiError(
      res.status,
      cloudflareChallenge ? "Edge challenge" : obj.title || "Request failed",
      detail,
      typeof data === "object" && data ? (data as Record<string, unknown>) : {},
      { retryAfterSeconds, cloudflareChallenge },
    );
  }

  return data as T;
}

export function apiBase() {
  return API_BASE;
}
