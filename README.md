# LeadOrbit

Multi-tenant real estate marketing SaaS: **Meta ads → landing leads → CRM**.

| Layer | Stack |
|-------|--------|
| Frontend | Next.js 16 + TypeScript + Tailwind (`frontend/`) |
| Backend | Java 21 + Spring Boot 3.4 (`backend/`) |
| Database | Supabase PostgreSQL (`database/supabase/migrations/`) |
| Deploy | Render dual services (`render.yaml`) |

## Quick start

### Backend (H2)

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

1. Open the Next app → **Start free** → register org.
2. Connect Meta → **Campaign Wizard** (answer questions → review → create PAUSED) → Lead inbox / CRM.
3. Optional: Creative Studio and Campaign Builder remain for advanced edits.

Legacy Thymeleaf UI remains on the backend (`/app/orgs/...`) during migration.

## Environment

See [`.env.example`](./.env.example), [`docs/DEPLOY_RENDER.md`](./docs/DEPLOY_RENDER.md), and [`docs/SECURITY.md`](./docs/SECURITY.md).

Key vars: `JWT_SECRET`, `TOKEN_ENCRYPTION_KEY`, `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `NEXT_PUBLIC_API_BASE_URL`, `DATABASE_*`, platform `META_ADS_*` (never exposed to the browser), optional `OPENAI_API_KEY`.

**Meta model:** LeadOrbit owns one Meta Developer App; each customer connects their own Ad Account (Meta bills them). See [`docs/META_INTEGRATION.md`](./docs/META_INTEGRATION.md).

## Docs

- [`docs/META_INTEGRATION.md`](./docs/META_INTEGRATION.md) — customer-owned Meta setup
- [`docs/ARCHITECTURE_AUDIT.md`](./docs/ARCHITECTURE_AUDIT.md) — baseline audit
- [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) — target monorepo architecture
- [`docs/DEPLOY_RENDER.md`](./docs/DEPLOY_RENDER.md) — dual Render deploy
- [`docs/SECURITY.md`](./docs/SECURITY.md) — controls and residual risks
- [`docs/GAPS.md`](./docs/GAPS.md) — incomplete features

## Test / build

```bash
cd backend && mvn test && mvn -DskipTests package
cd frontend && npm run lint && npm run build
```

## Supabase

Project ref `kqmuxocbmtydkxdvmypy`. Apply migrations in `database/supabase/migrations/` for production SaaS tables. Render must use the **pooler** JDBC host (IPv4).
