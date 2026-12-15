# Deploy LeadOrbit on Render (dual service)

## Services

| Service | Root / Docker | Runtime | Notes | Health |
|---------|---------------|---------|-------|--------|
| `leadorbit` (existing `leadorbit-tsaf`) | **repo root** `Dockerfile` | Docker | Combined Next.js UI + Spring API (Next on `$PORT`, Spring on 8081, `/api-proxy`) | `/` or `/livez` via proxy |
| `leadorbit-frontend` (optional split) | `frontend/` | Node | Only if you prefer two services | `/` |

Blueprint: repo-root [`render.yaml`](../render.yaml) (`rootDir: .`, `dockerfilePath: ./Dockerfile`).

**Render dashboard:** set **Root Directory** to blank / `.` (not `backend`). The combined image needs `frontend/` + `backend/` in the Docker context.

**Do not** point the live service at `backend/Dockerfile.prebuilt` (needs a committed JAR) or `backend/Dockerfile` alone if you want the new Next UI on the same host.

### If Launch shows “Database unreachable”

1. Open Render → `leadorbit` → **Environment**.
2. Confirm:
   - `SPRING_PROFILES_ACTIVE=supabase`
   - `DATABASE_URL=jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres?sslmode=require&prepareThreshold=0`
   - `DATABASE_USERNAME=postgres.kqmuxocbmtydkxdvmypy`
   - `DATABASE_PASSWORD` = Supabase DB password (Dashboard → Project Settings → Database)
3. Save → **Manual Deploy** → Clear build cache & deploy.
4. Check `https://leadorbit-tsaf.onrender.com/api/v1/health` — expect `"db":"up"`.

Render free apps sleep; the first request after idle can fail until the DB pool warms. Refresh once after wake.

### Why “no change” or Docker COPY failures after the monorepo push

- Render deploys from **GitHub**, not Cursor Origin. Monorepo files must exist on `github.com/.../LeadOrbit` `main`.
- Preferred Dockerfiles (`/` or `backend/Dockerfile`) run **Maven** and need `backend/.mvn/settings.xml`.
- The old prebuilt path (`COPY deploy/leadorbit.jar`) is only in `backend/Dockerfile.prebuilt` and must not be the active Render Dockerfile.

## Environment variables

### Frontend

| Variable | Purpose |
|----------|---------|
| `PORT` | Render sets; default script uses `34127` locally |
| `NEXT_PUBLIC_API_BASE_URL` | Public backend URL, e.g. `https://leadorbit-backend.onrender.com` |

### Backend

| Variable | Purpose |
|----------|---------|
| `SPRING_PROFILES_ACTIVE` | `supabase` on Render |
| `DATABASE_URL` | Supabase **pooler** JDBC URL (IPv4) |
| `DATABASE_USERNAME` | `postgres.<project-ref>` |
| `DATABASE_PASSWORD` | Supabase DB password |
| `JWT_SECRET` | ≥32 char secret |
| `FRONTEND_URL` | Public Next.js URL (OAuth redirect target) |
| `CORS_ALLOWED_ORIGINS` | Comma-separated frontend origins |
| `APP_URL` | Public backend URL (Meta redirect base) |
| `META_ADS_APP_ID` / `META_ADS_APP_SECRET` / `META_ADS_LOGIN_CONFIG_ID` | Platform Meta App (required in production) |
| `META_ADS_OAUTH_REDIRECT_URI` | `https://<host>/api/v1/meta/oauth/callback` |
| `META_ADS_DEMO_MODE` | Must be `false` on Render |
| `META_ADS_ALLOW_ENV_FALLBACK` | Must be `false` on Render |
| `TOKEN_ENCRYPTION_KEY` | Required — Meta token AES-GCM key (not JWT secret) |
| `META_WEBHOOK_VERIFY_TOKEN` | Leadgen hub verify |
| `META_GRAPH_API_VERSION` | Optional (default `v21.0`) |
| `OPENAI_API_KEY` | Optional platform image/copy fallback; org BYOK preferred for Creative Studio images |
| `OPENAI_IMAGE_MODEL` | Optional (default `gpt-image-2.5-sunburst`). `gpt-image-1` shut down 23 Oct 2026. |
| `GEMINI_API_KEY` | **Required for Creative Studio Videos** — Gemini Omni Flash (`gemini-omni-1.2-flash`) via Interactions API. Never invent completed videos without this key. |
| `GEMINI_VIDEO_MODEL` | Optional (default `gemini-omni-1.2-flash`). Veo 3.1 Preview models were shut down on the Gemini API. |
| `HEYGEN_API_KEY` | Optional — AI Creator avatar provisioning / presenter videos (HeyGen **v3** APIs) |
| `HEYGEN_WEBHOOK_SECRET` | Optional — HMAC secret for `POST /api/v1/webhooks/heygen` (polling remains the fallback) |
| `FFMPEG_PATH` | Optional (default `ffmpeg`) — final composition (captions/CTA/logo/avatar PiP/music). Ensure `ffmpeg` is on the Render image PATH. |
| `AI_COMPOSE_CONCURRENCY` | Optional (default `1`) — max parallel FFmpeg compose jobs on the dedicated in-process worker |
| `AI_COMPOSE_POLL_MS` | Optional (default `4000`) — compose reclaim poll interval |
| `AI_COMPOSE_HEARTBEAT_MS` | Optional (default `10000`) — compose progress heartbeat |
| `SUPABASE_URL` / `SUPABASE_SERVICE_ROLE_KEY` | Required to persist generated videos/images to Storage (service role / `sb_secret_`, not publishable) |
| `SUPABASE_STORAGE_BUCKET` | Default `leadorbit-media` — must be **private** |
| `LEADORBIT_SUPABASE_PREFER_SIGNED_URLS` | Default `true` — uploads fail closed if signed URL cannot be minted |

**Do not set `FAL_KEY`** — fal.ai was removed from Creative Studio.

**Video compose hosting:** Free Render web services hibernate and do **not** support a separate Background Worker. See [`docs/creative-studio-video-compose-worker.md`](./creative-studio-video-compose-worker.md) for the in-process worker behavior and the **paid plan** change required for production-grade isolation.

See [`docs/META_INTEGRATION.md`](./META_INTEGRATION.md) for the customer-owned Ad Account model.
| `SUPABASE_ANON_KEY` | Project metadata / client publishable key (not for video uploads) |

**Never commit secrets.** Set sync:false values in the Render dashboard.

### Meta OAuth redirect

`META_ADS_OAUTH_REDIRECT_URI` must be:

`https://<backend-host>/api/v1/meta/oauth/callback`

and registered in the Meta app. After callback, users land on `FRONTEND_URL/app/{orgId}/meta`.

## CORS

Backend `leadorbit.cors.allowed-origins` must include the exact frontend origin (scheme + host + port).

## Database migrations

Apply SQL under `database/supabase/migrations/` in Supabase SQL editor (or CLI) before relying on SaaS auth/CRM tables in production. Local H2 applies `schema.sql` (includes SaaS tables) on startup.

## Health checks

- Backend: `GET /livez`, `GET /api/v1/health`, `GET /actuator/health`
- Frontend: `GET /`

## Rollback

1. Render → service → **Rollback** to previous deploy.
2. Or redeploy a known-good git SHA on `main`.
3. Database migrations are additive — do not drop columns without a reverse plan.

## Local dual-process

```bash
# terminal 1
cd backend && mvn spring-boot:run

# terminal 2
cd frontend && npm run dev
# http://127.0.0.1:34127  → API http://127.0.0.1:43127
```
