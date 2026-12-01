# Security controls

## Implemented

- JWT bearer auth (jjwt), BCrypt passwords
- Org membership checks on org-scoped APIs
- Role gates: Meta connect/disconnect (owner/admin), property delete (owner/admin)
- Meta access tokens stored server-side only (`lo_meta_connections`); public DTOs omit secrets
- OAuth state = `orgId.nonce`; pending token bound to org
- Public lead ingest rate-limited (30 req/min/IP/path)
- Problem+JSON errors; validation on auth/property payloads
- Audit log for auth, Meta, launch, CRM, creatives
- CORS allowlist via env
- H2 console only on `local` profile

## Residual risks (not production-complete)

- Legacy Thymeleaf `/app/**` UI remains unauthenticated during migration
- JWT secret default exists for local only — must set `JWT_SECRET` in production
- In-memory rate limiter is per-instance (not shared across replicas)
- Meta token encryption-at-rest not yet applied (DB access = token access)
- Instant Form webhook ingestion not implemented
- Meta Insights spend/CPL sync not implemented (reports omit fabricated numbers)

## Production checklist before claiming “production-ready”

- [ ] `JWT_SECRET` rotated and unique
- [ ] Thymeleaf mutating paths removed or authenticated
- [ ] SaaS migrations applied on Supabase
- [ ] CORS locked to frontend origin(s)
- [ ] Meta redirect URI matches backend
- [ ] Tenant isolation tests green in CI
