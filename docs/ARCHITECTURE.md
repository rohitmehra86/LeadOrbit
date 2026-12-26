# LeadOrbit — Target Architecture

## Monorepo

```
LeadOrbit/
  frontend/     Next.js 16 + TypeScript (App Router) — Render Node service
  backend/      Spring Boot 3.4 / Java 21 — Render Docker service
  database/     Supabase SQL migrations
  docs/         Architecture, deploy, security notes
  docker-compose.yml
  render.yaml
```

## Runtime topology

- **Browser** → Next.js (`FRONTEND_URL`) → REST (`NEXT_PUBLIC_API_BASE_URL`) → Spring Boot
- **Spring Boot** → Supabase Postgres (pooler on Render) + Meta Graph API + optional OpenAI
- **Meta OAuth callback** → backend `/api/v1/meta/oauth/callback` → redirect to frontend `/app/{orgId}/meta`

## Auth & tenancy

- Production login uses Supabase Auth. The API maps the access token to `lo_users` through `auth_user_id`
- Local development can still issue a LeadOrbit JWT (`Authorization: Bearer`)
- `lo_users`, `lo_orgs`, `lo_org_members` plus permission roles
- Every `/api/v1/orgs/{orgId}/**` mutating/read path checks membership (and role where required)
- Public: `/api/v1/auth/**`, `/api/v1/public/**`, OAuth callback, health, creative templates catalog
- Audit: `lo_audit_log` for register, Meta connect, launch, CRM, creatives

## Product modules

| Module | Backend | Frontend route |
|--------|---------|----------------|
| Auth / onboarding | `AuthController`, `OrgApiController` | `/login`, `/register`, `/onboarding` |
| Dashboard | `GET .../dashboard` | `/app/{orgId}/dashboard` |
| Properties | `PropertyApiController` | `/app/{orgId}/properties` |
| Meta Connect | `MetaApiController` | `/app/{orgId}/meta` |
| Creative Studio | `CreativeApiController` | `/app/{orgId}/studio` |
| Campaign builder | `MetaApiController` launch | `/app/{orgId}/marketing` |
| Campaigns | `CampaignApiController` | `/app/{orgId}/campaigns` |
| Leads | `LeadApiController` | `/app/{orgId}/leads` |
| CRM | `CrmApiController` | `/app/{orgId}/crm` |
| Team | `OrgApiController` members | `/app/{orgId}/team` |
| Reports | dashboard aggregates | `/app/{orgId}/reports` |
| Settings | `OrgApiController` settings | `/app/{orgId}/settings` |

## Legacy Thymeleaf

HTML screens under `/app/orgs/...` remain for transition and are still `permitAll`. Prefer the Next.js app for production traffic. Remove Thymeleaf only after cutover sign-off.
