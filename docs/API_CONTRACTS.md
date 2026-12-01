# LeadOrbit API contracts (v1)

Base URL: backend host (local `http://127.0.0.1:43127`, Render `https://leadorbit-tsaf.onrender.com`).

Auth: `Authorization: Bearer <jwt>` when `API_AUTH_REQUIRED=true`. During Thymeleaf cutover default is `false`.

## Auth

| Method | Path | Body | Notes |
|--------|------|------|-------|
| POST | `/api/v1/auth/register` | email, password, fullName, organizationName | Returns token + orgs |
| POST | `/api/v1/auth/login` | email, password | Returns token + orgs |
| GET | `/api/v1/auth/me` | — | Current user + memberships |

## Org

| Method | Path | Notes |
|--------|------|-------|
| POST | `/api/v1/orgs` | Create org (auth) |
| GET | `/api/v1/orgs/{orgId}/dashboard` | Counts, pipeline, recent |
| GET | `/api/v1/orgs/{orgId}/members` | Team list |
| POST | `/api/v1/orgs/{orgId}/members` | Invite existing user |
| GET | `/api/v1/orgs/{orgId}/settings` | Role + meta public |

## Properties / CRM / Campaigns / Creatives / Meta / Leads

See controllers under `backend/src/main/java/com/leadorbit/web/`. Public lead ingest: `POST /api/v1/public/forms/{orgId}/submit` (rate limited).

Errors: `application/problem+json` with `title`, `status`, `detail`.
