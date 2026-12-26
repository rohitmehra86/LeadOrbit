# Security controls

## Implemented

- Production identity is Supabase Auth. Local tests keep JWT bearer auth, BCrypt passwords, and `jti` session tracking
- Org membership checks on org-scoped APIs; permission-based RBAC
- Google sign-in is hidden unless the Auth provider is enabled
- Auth password, MFA, session-link, invite-accept, and Google callback paths are rate-limited
- MFA recovery codes are hashed at rest; org MFA policy and Super Admin MFA are enforced by the API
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
- [ ] Apply `20261226120000_lo_auth_gaps.sql`, `20261226160000_lo_org_invitation_profile.sql`, and `20261226170000_lo_team_manager.sql` in filename order on staging before production
- [ ] CORS locked to frontend origin(s)
- [ ] Staging OAuth + campaign create verified with a real Meta test ad account
