# Production 512 MB memory stability (Free Render)

## Root cause

Combined Docker (Next.js + Spring Boot + optional FFmpeg) on Render Free **512 MB** OOMed when:

1. `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75.0` (~384 MB heap) left almost no room for Node, JVM native, or FFmpeg.
2. FFmpeg composition held multiple copies of video bytes (`download` + `readAllBytes` + upload).
3. Jobs stuck at ~88% when compose stalled or the instance died mid-FFmpeg.

## Fixes in this release

| Area | Change |
|------|--------|
| JVM | `MaxRAMPercentage=40`, `-Xms32m`, metaspace 96m, code cache 48m, `ExitOnOutOfMemoryError` — Dockerfile **and** `render.yaml` aligned |
| Node | `NODE_OPTIONS=--max-old-space-size=160`; standalone `node server.js` (not `next start`) |
| Compose flag | `AI_VIDEO_COMPOSE_ENABLED=false` (default): checkpoint Gemini raw → Creative Library → **completed** with `videoKind=raw` |
| FFmpeg path | File/stream downloads + `composeToFile` + `uploadFixedFromFile`; `-threads 1`; temp cleanup |
| Stuck 88% | Compose disabled → raw-complete; reclaim recovers composing jobs without re-billing Gemini |
| Diagnostics | `ProcessMemoryDiagnostics` stage logs; `/livez` reports `heapUsedMb` / `heapMaxMb` |

## Supabase migrations

**None required.** Pipeline phases and leases live in `lo_ai_jobs.result_json`. Existing Creative Studio migrations already cover jobs, assets, creators, webhooks, RLS.

## Render env vars to set / confirm

| Key | Value |
|-----|--------|
| `JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=40.0 -XX:+UseContainerSupport -Xms32m -XX:MaxMetaspaceSize=96m -XX:ReservedCodeCacheSize=48m -XX:+ExitOnOutOfMemoryError` |
| `NODE_OPTIONS` | `--max-old-space-size=160` |
| `AI_VIDEO_COMPOSE_ENABLED` | `false` |
| `AI_VIDEO_MAX_RAW_MB` | `12` |
| `AI_COMPOSE_CONCURRENCY` | `1` (do **not** set to `0` until a paid dedicated worker is verified) |

Blueprint `render.yaml` already encodes these for `leadorbit` / staging. If the live service has dashboard overrides, update them to match.

## Remaining Free-tier limits

- Gemini (and any large download) can still spike RSS; Free is best-effort for video **generation**.
- No separate FFmpeg worker on Free; composition stays off until RAM upgrades.
- Instance hibernation on Free can still interrupt long jobs; durable checkpoints resume without re-billing Gemini when raw exists.
- Unit tests do **not** prove 512 MB container RSS; validate via Render Events + `/livez` heap fields after deploy.

## Manual QA (no paid APIs required)

1. Hit `https://leadorbit-tsaf.onrender.com/livez` — expect `status=ok` and heap fields.
2. Confirm deploy commit matches merge SHA.
3. Open Creative Studio → Library — images still list; no cross-org bleed.
4. Optional (paid, with approval): generate a short Gemini video — expect completed raw asset, not stuck at 88%, UI note “composition skipped”.
5. Watch Render Events for OOM after smoke traffic.
