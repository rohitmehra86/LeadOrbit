# LeadOrbit

Multi-tenant AI real-estate marketing SaaS: **properties → AI creatives → Maps audiences → Meta ads (PAUSED by default) → leads → CRM → analytics → billing**.

| Layer | Stack |
|-------|--------|
| Frontend | Next.js App Router + TypeScript + Tailwind (`frontend/`) |
| Backend | Java 21 + Spring Boot 3.4 (`backend/`) |
| Database | Supabase PostgreSQL (`database/supabase/migrations/`) |
| Storage | Supabase Storage (signed URLs preferred) |
| Deploy | Render backend + Vercel/frontend config |

## Quick start

### Backend (H2 local)

```bash
cd backend
mvn spring-boot:run
# http://127.0.0.1:43127
```

### Frontend

```bash
cd frontend
cp .env.example .env.local   # optional
npm install
npm run dev
# http://127.0.0.1:34127
```

1. Register → create org.
2. Add a property (verified facts only).
3. Settings → AI Providers (BYOK).
4. Creative Studio → Images / Videos / AI Creator / Library (OpenAI copy/images+edits, Gemini Omni video, HeyGen v3 avatars, FFmpeg compose). See [`docs/CREATIVE_STUDIO_VIDEO.md`](./docs/CREATIVE_STUDIO_VIDEO.md) and [`docs/creative-studio-video-compose-worker.md`](./docs/creative-studio-video-compose-worker.md) (async compose worker + Render Free 512 MB safety: `AI_VIDEO_COMPOSE_ENABLED=false` publishes raw Gemini video without FFmpeg).
5. Campaign Wizard → audience (Maps when key set) → creatives → review → create **PAUSED** Meta campaign.
6. Campaigns → **Activate** only with explicit confirmation.
7. Landing / Instant Form leads → CRM scoring → Reports.

## Environment

See [`.env.example`](./.env.example), [`docs/PRODUCT_READINESS.md`](./docs/PRODUCT_READINESS.md), [`docs/DEPLOY_RENDER.md`](./docs/DEPLOY_RENDER.md), [`docs/META_INTEGRATION.md`](./docs/META_INTEGRATION.md), [`docs/SECURITY.md`](./docs/SECURITY.md).

Critical: `JWT_SECRET`, `TOKEN_ENCRYPTION_KEY`, `API_AUTH_REQUIRED=true` (production), `DATABASE_*`, `SUPABASE_*`, platform `META_ADS_*` (never `NEXT_PUBLIC_*`), `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY`, `LEADORBIT_MANAGED_AI_ENABLED=false` unless entitled.

## Docs

- [`docs/PRODUCT_READINESS.md`](./docs/PRODUCT_READINESS.md) — readiness verdict, tests, blockers
- [`docs/META_INTEGRATION.md`](./docs/META_INTEGRATION.md) — customer-owned Meta setup
- [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) — architecture
- [`docs/GAPS.md`](./docs/GAPS.md) — residual gaps

## Test / build

```bash
cd backend && mvn test && mvn -DskipTests package
cd frontend && npm run lint && npm run typecheck && npm run build
```
