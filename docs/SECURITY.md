# Security controls

## Implemented

- JWT bearer auth (jjwt), BCrypt passwords; session `jti` tracking + logout revoke
- Org membership checks on org-scoped APIs; RBAC owner/admin/manager/agent
- Meta access tokens stored server-side only (`lo_meta_connections`); public DTOs omit secrets
- Meta tokens encrypted at rest with AES-GCM (`enc:v1:`) via `TOKEN_ENCRYPTION_KEY`
- OAuth: cryptographically random nonce, pending bound to org + initiating user, 15m expiry, one-time consume
- Long-lived token exchange required (short-lived not silently accepted as long-lived)
- Selected Meta asset IDs validated server-side against Graph before save
- Explicit `replaceExisting` required to overwrite an org’s Meta connection
- Production startup validation: Meta app credentials, Login config, encryption key; demo/env-fallback forbidden
- Public lead ingest rate-limited (30 req/min/IP/path)
- Problem+JSON errors; audit log for auth, Meta, launch, CRM
- CORS allowlist via env; H2 console only on `local`

## Meta customer-owned accounts

- LeadOrbit owns the platform Meta App only
- Customers connect their own Business / Ad Account / Pages; Meta bills the customer Ad Account
- No customer advertising payment credentials are collected
- See `docs/META_INTEGRATION.md`

## Residual risks

- Legacy Thymeleaf `/app/**` UI may remain weakly authenticated during migration — set `API_AUTH_REQUIRED=true` for production cutover
- In-memory rate limiter is per-instance
- Supabase RLS is deny-by-default for PostgREST; Java app uses service DB credentials
- Live Meta App Review / Business Verification must be completed outside this repo

## Production checklist

- [ ] `JWT_SECRET` and `TOKEN_ENCRYPTION_KEY` unique and strong
- [ ] `META_ADS_DEMO_MODE=false`, `META_ADS_ALLOW_ENV_FALLBACK=false`
- [ ] Meta App ID/Secret/Login config + redirect URI set on Render
- [ ] Apply Supabase migration `20261202120000_lo_meta_oauth_harden.sql`
- [ ] CORS locked to frontend origin(s)
- [ ] Staging OAuth + campaign create verified with a real Meta test ad account
