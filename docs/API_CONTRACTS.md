# LeadOrbit API contracts (v1)

Base URL: backend host (local `http://127.0.0.1:43127`, Render `https://leadorbit-tsaf.onrender.com`).

Auth: `Authorization: Bearer <token>` when `API_AUTH_REQUIRED=true`. Production uses a Supabase access token. Local development can still use a LeadOrbit JWT.

## Auth

| Method | Path | Body | Notes |
|--------|------|------|-------|
| POST | `/api/v1/auth/register` | email, password, fullName, organizationName | JWT fallback only. Supabase signup is browser-side |
| POST | `/api/v1/auth/login` | email, password | JWT fallback only |
| POST | `/api/v1/auth/supabase/prepare-login` | email, password | Always `{ok:true}`. Imports an existing user after a matching password |
| POST | `/api/v1/auth/session` | optional name/org | Links a Supabase access token to `lo_users` |
| GET | `/api/v1/auth/providers` | — | `google` is true only when the Google provider is actually enabled |
| GET | `/api/v1/auth/me` | — | Current user + memberships |
| POST | `/api/v1/auth/password/change` | currentPassword, newPassword | Confirms current password, revokes other sessions |
| POST | `/api/v1/auth/password/reset` | token, password | Revokes every session |
| POST | `/api/v1/auth/mfa/recovery` | recoveryCode | Single-use recovery code |
| GET | `/api/v1/auth/activity` | — | Recent `auth.*` audit rows for the signed-in user |
| GET/PUT | `/api/v1/orgs/{orgId}/security/mfa-policy` | mfaPolicy | `optional`, `admins`, or `all` |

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
