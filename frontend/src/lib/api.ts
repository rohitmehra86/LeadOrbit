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

  constructor(status: number, title: string, detail: string, body: Record<string, unknown> = {}) {
    super(detail);
    this.status = status;
    this.title = title;
    this.body = body;
  }
}

type RequestOptions = {
  method?: string;
  token?: string | null;
  body?: unknown;
  formData?: FormData;
  timeoutMs?: number;
};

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
    throw new ApiError(
      res.status,
      obj.title || "Request failed",
      obj.detail || obj.message || res.statusText,
      typeof data === "object" && data ? (data as Record<string, unknown>) : {},
    );
  }

  return data as T;
}

export function apiBase() {
  return API_BASE;
}
