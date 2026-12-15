# Cloudflare exception for Creative Studio job polling

## Context

Production polls:

`GET /api-proxy/api/v1/orgs/{orgId}/creative-studio/videos/jobs/{jobId}`

Observed failure mode:

- HTTP **429**
- Body: Cloudflare **“Just a moment…”** HTML challenge (not JSON)
- Headers on the same host show `server: cloudflare`, `cf-ray`, and `x-render-origin-server: Render`

`leadorbit-tsaf.onrender.com` is fronted by **Render’s managed Cloudflare CDN** (`*.onrender.com.cdn.cloudflare.net`). Authenticated same-origin XHR polls every ~2–3s can trip edge bot / rate protections.

Spring `RateLimitFilter` does **not** rate-limit GET job polls (only selected POST/PUT paths). The 429 HTML is from the **edge**, not the LeadOrbit backend.

## What we cannot change from this repo

Render’s managed Cloudflare zone for `*.onrender.com` is **not** customer-editable (no Bot Fight Mode skip rules). Do **not** disable Cloudflare or website-wide security.

## Exact rule (when you control a Cloudflare zone)

Use this when LeadOrbit is served on a **custom domain** you proxy through Cloudflare (Pro+ recommended so **Super Bot Fight Mode** can be skipped; free **Bot Fight Mode** cannot be skipped by custom rules).

### Dashboard steps

1. Cloudflare → **Security** → **Security rules** → **Create rule** → **Custom rules**
2. **Rule name:** `Allow Studio authenticated API polls`
3. **Expression (Edit expression):**

```txt
(http.request.uri.path contains "/api-proxy/api/v1/") and (http.request.method eq "GET") and (len(http.request.headers["authorization"]) > 0)
```

4. **Action:** `Skip`
5. **Skip these components** (check only):
   - All rate limiting rules
   - Super Bot Fight Mode  
   Optionally also: All managed rules *(only if they also challenge API polls — prefer leaving managed rules on)*
6. **Place** the rule **above** broader challenge/block rules
7. **Deploy**

### What this does / does not do

| Keeps | Does not weaken |
|-------|-----------------|
| JWT auth on Spring | No global Bot Fight off |
| Org membership / tenant checks | No skip for unauthenticated traffic |
| Backend write rate limits (`RateLimitFilter`) | No skip for POST generate/upload |
| TLS / DDoS at Cloudflare | Site-wide security remains |

Narrower alternative (videos only):

```txt
(http.request.uri.path contains "/creative-studio/") and (http.request.uri.path contains "/jobs/") and (http.request.method eq "GET") and (len(http.request.headers["authorization"]) > 0)
```

### API (Rulesets) sketch

```json
{
  "action": "skip",
  "expression": "(http.request.uri.path contains \"/api-proxy/api/v1/\") and (http.request.method eq \"GET\") and (len(http.request.headers[\"authorization\"]) > 0)",
  "action_parameters": {
    "phases": ["http_ratelimit", "http_request_sbfm"]
  },
  "description": "Allow Studio authenticated API polls"
}
```

## Render-only (`*.onrender.com`)

1. Rely on the app fix: exponential backoff + jitter, `Retry-After`, no concurrent polls, stop on terminal status.
2. If 429 HTML persists under light polling, open a Render support ticket citing `cf-ray` IDs and ask whether managed bot/rate limits can allowlist path prefix `/api-proxy/api/v1/` for requests with `Authorization`.
3. Prefer moving production to a custom domain on Cloudflare Pro+ and applying the Skip rule above.

## App-side companion

Frontend `startJobPoller` (`frontend/src/lib/jobPoll.ts`) treats Cloudflare HTML / 429 as **transient**. It never marks the Gemini generation job failed for poll transport errors.
