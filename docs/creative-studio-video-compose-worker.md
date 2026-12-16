# Creative Studio video compose worker

## Problem

Gemini generation completed, then jobs sat at **88%** while FFmpeg ran **synchronously on the AI job scheduler thread**. On Render free, that long CPU work coincided with **503 hibernate-wake-error** / process stalls, leaving jobs stuck mid-pipeline.

## Solution (this change)

1. **Generate → durable raw checkpoint → hand off**
   - After Gemini succeeds, upload raw bytes to `ai-videos-raw/gemini-raw-{jobId}.mp4`.
   - Persist `result_json` with `phase=composing` and `rawStoragePath`.
   - Scheduler returns immediately (no FFmpeg on that thread).

2. **Dedicated `VideoComposeWorker`**
   - Separate thread pool, default **concurrency = 1**.
   - Heartbeats every ~10s while composing (`progress` 82–91, `updated_at`).
   - Upload final object with deterministic path `ai-videos/gemini-{jobId}.mp4` (upsert / idempotent).
   - Create library asset once; skip if `asset_id` / checkpoint already present.

3. **Restart recovery**
   - Stuck recovery **does not re-queue** video jobs that already have `rawStoragePath`.
   - Reclaim poll resumes compose/upload only — **never repeats Gemini**.

4. **Graceful shutdown**
   - Stops accepting work, cancels active FFmpeg, leaves durable `composing` checkpoint (no corrupted “fake complete”).

5. **Error classification**
   - Failures prefixed / tagged: `provider`, `ffmpeg`, `storage`, `database`, `infra`.
   - Studio Videos UI shows stage + kind.

## Durable phases

| Phase | Meaning | Typical progress |
|-------|---------|------------------|
| `queued` | Waiting for claim | 0 |
| `generating` | Gemini Interactions API | 10–78 |
| `composing` | FFmpeg on compose worker | 82–91 |
| `uploading` | Final Storage upload | 93–98 |
| `completed` | Asset ready | 100 |
| `failed` | Terminal failure | 100 |

No new DB migration required — phases live in `result_json`.

## Hosting: Render free vs production-ready

| Capability | Current blueprint (`plan: free`) | Required for production-grade isolation |
|------------|----------------------------------|----------------------------------------|
| Combined web Docker (Next + Spring) | Yes | Keep |
| In-process compose worker (this PR) | Yes — mitigates scheduler stall | Keep as fallback |
| Separate Render **Background Worker** | **Not available on free** | **Starter (or higher) Background Worker** |
| No free-tier hibernate mid-compose | No — free web sleeps | Paid web that does not sleep, or always-on worker |

**Honest status:** the in-process worker is a **real architectural fix** (FFmpeg off the job poller, checkpoints, recovery, heartbeats). It is **not** a full substitute for a separate always-on worker on a paid Render plan: free web instances can still hibernate or OOM during FFmpeg.

### Exact paid Background Worker requirements

Render **free** does not offer `type: worker`. To isolate FFmpeg from the web process:

| Item | Requirement |
|------|-------------|
| Account / plan | Render **Starter** (or higher) for a Background Worker service |
| Web service | Prefer **Starter+** (or equivalent non-sleeping) so API/UI does not hibernate mid-job |
| New service | `type: worker`, same Docker image as `leadorbit`, region `singapore` |
| Worker start | Run Spring only (no Next). Until a compose-only entrypoint exists, run the JAR with `SPRING_PROFILES_ACTIVE=supabase` and `AI_COMPOSE_CONCURRENCY=1` |
| Web compose offload | Set `AI_COMPOSE_CONCURRENCY=0` on the web service so only the worker reclaim loop runs FFmpeg |
| Shared secrets | Same `DATABASE_*`, `SUPABASE_*`, `FFMPEG_PATH`, `GEMINI_API_KEY` (worker should not call Gemini if checkpoints exist; key unused for reclaim) |
| Concurrency | Keep worker `AI_COMPOSE_CONCURRENCY=1` until RAM/CPU headroom is measured |
| Health | Worker has no HTTP health path; rely on Render process liveness + job heartbeats in `lo_ai_jobs.updated_at` |

```yaml
# render.yaml — enable ONLY after upgrading off free
- type: worker
  name: leadorbit-video-compose
  runtime: docker
  plan: starter
  region: singapore
  dockerfilePath: ./Dockerfile
  dockerContext: .
  # Combined image still starts Next via render-start.sh today.
  # Preferred follow-up: worker-only ENTRYPOINT that runs:
  #   java $JAVA_TOOL_OPTIONS -jar /app/app.jar
  envVars:
    - key: SPRING_PROFILES_ACTIVE
      value: supabase
    - key: AI_COMPOSE_CONCURRENCY
      value: "1"
    - key: AI_COMPOSE_POLL_MS
      value: "4000"
    - key: FFMPEG_PATH
      value: ffmpeg
    # Mirror DATABASE_URL / DATABASE_PASSWORD / SUPABASE_* / JWT not required for compose reclaim
```

On the **web** service after the worker is live: set `AI_COMPOSE_CONCURRENCY=0`.

Until that plan change is approved and deployed, treat video compose as **best-effort on free** (in-process worker) and prefer short ads / compose-light jobs during customer demos.

## Free-tier safety mode (512 MB)

On Render Free, Next + Spring + FFmpeg cannot share 512 MB safely. Production defaults:

| Env | Free default | Purpose |
|-----|--------------|---------|
| `JAVA_TOOL_OPTIONS` | `MaxRAMPercentage=40` + metaspace/codecache caps | Keep JVM well under 512 MB |
| `NODE_OPTIONS` | `--max-old-space-size=160` | Cap Next.js V8 heap |
| `AI_VIDEO_COMPOSE_ENABLED` | `false` | **Skip FFmpeg**; publish Gemini raw video to Creative Library |
| `AI_VIDEO_MAX_RAW_MB` | `12` | Refuse to buffer oversized Gemini outputs |
| `AI_COMPOSE_CONCURRENCY` | `1` | Keep reclaim alive so stuck `composing` jobs raw-complete |

When compose is disabled:

1. Gemini may still run (subject to size/memory limits).
2. Raw video is checkpointed to Supabase Storage.
3. Job completes with `videoKind=raw`, `compose=skipped` — never stuck at 88%.
4. UI labels the asset as uncomposed raw.
5. Recovery never re-bills Gemini when `rawStoragePath` exists.

Enable `AI_VIDEO_COMPOSE_ENABLED=true` only on a larger host or dedicated worker (`scripts/render-worker-start.sh`).

**Honest limit:** Gemini generation itself can still spike RSS on Free. If generation OOMs, keep video demos off Free until RAM is upgraded — do not re-enable FFmpeg to “fix” that.

Future split (when budget allows): Next web · Spring API · FFmpeg worker via `render-worker-start.sh`. Do not set web `AI_COMPOSE_CONCURRENCY=0` until that worker is verified.

## Config

| Env | Default | Purpose |
|-----|---------|---------|
| `AI_VIDEO_COMPOSE_ENABLED` | `false` | When false, skip FFmpeg and complete from raw checkpoint |
| `AI_VIDEO_MAX_RAW_MB` | `12` | Max Gemini raw size accepted on this host |
| `AI_COMPOSE_CONCURRENCY` | `1` | Max parallel FFmpeg jobs (`0` = disabled on this process; dedicated worker owns compose) |
| `AI_COMPOSE_POLL_MS` | `4000` | Reclaim interval |
| `AI_COMPOSE_HEARTBEAT_MS` | `10000` | Progress heartbeats |

## Manual QA checklist

1. **No paid generation in CI** — unit tests mock Gemini / Storage / FFmpeg.
2. Enqueue a Studio video with `compose=true` on staging (paid key only with approval).
3. Confirm job JSON shows `phase` moving: `generating` → `composing` → `uploading` → `completed`.
4. Progress must **not** sit forever at 88; composing should tick 82–91.
5. Kill / redeploy mid-compose: job retains `rawStoragePath`, resumes compose **without** a second Gemini charge.
6. Failed FFmpeg shows `[ffmpeg] …` / `errorKind=ffmpeg` in UI.
7. Failed upload shows storage classification; reclaim can retry while raw exists.
8. Confirm org isolation: signed URLs / paths stay under the job’s `org_id`.
9. Confirm Cloudflare / auth unchanged (no security bypass).
10. After paid worker exists: verify web stays responsive while compose runs on the worker service.

## Deploy checklist

1. Merge + deploy combined Docker as today (no migration).
2. Set `AI_COMPOSE_CONCURRENCY=1` on Render (optional; default is 1).
3. Watch logs for `video-compose-worker` / `Compose failed` kinds.
4. Do **not** apply production SQL migrations for this change (none required).
5. Document Render plan upgrade before claiming “production-ready isolation.”
