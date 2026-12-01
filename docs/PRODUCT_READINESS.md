# LeadOrbit product readiness (honest assessment)

**Date:** 2026-12-02 (Asia/Calcutta)  
**Branch:** `main` (see latest commit after production-gaps push)

## Readiness classification

| Gate | Status |
|------|--------|
| Development complete | **No** — production-critical foundations expanded; live provider credentials still required |
| Staging deployed | **Partial** — Render API/container + linked Supabase migrations applied |
| Staging acceptance tests passed | **Partial** — automated unit/API security tests pass; full customer journey not sandbox-verified end-to-end |
| Security validated | **Partial** — token encryption, session revoke, RBAC matrix, signed webhook verifiers + regression tests; RLS still deny-by-default without JWT claims policies for PostgREST |
| Production deployment verified | **No** |
| Commercial launch ready | **No** |

## Verified in this cut (evidence)

### Security
- Meta + OAuth pending tokens encrypted at rest with AES-GCM (`enc:v1:`) via `TokenCrypto` (`TOKEN_ENCRYPTION_KEY`).
- JWT sessions recorded with `jti`; `/api/v1/auth/logout` revokes; password reset revokes all sessions.
- Org roles: owner / admin / manager / agent with `OrgRole` helpers; property/meta/billing/assign hardened.
- Tenant isolation test + new RBAC/session regression test.
- `mvn test` green including `TokenCryptoTest`, `PaymentProvidersSignatureTest`, `RbacAndSessionTest`, `AuthTenantIsolationTest`.

### Email
- Resend transactional provider integrated (`RESEND_API_KEY`).
- Verify / reset / invite attempt real delivery; responses report `delivered=false` + error when provider missing — never fake success.
- Accept-invite flow + `/accept-invite` page.

### Billing
- Razorpay order create + Stripe Checkout Session create when credentials present.
- Checkout leaves subscription `pending_payment`.
- Signed Razorpay (`X-Razorpay-Signature`) and Stripe (`Stripe-Signature`) webhooks required to activate.
- Cancel / past_due / renew period end fields; server-side `QuotaService` on AI, leads, campaigns, seats.
- Without provider keys, checkout returns service unavailable (tested).

### Meta
- Instant Form webhook verify (hub challenge) + HMAC `X-Hub-Signature-256` ingestion with idempotent `leadgen_id`.
- Insights endpoint pulls campaign spend/impressions/clicks/leads/CPL from Meta when connected.
- Token refresh via long-lived exchange.

### Media
- Supabase Storage upload API with content-type/size validation; fails honestly without `SUPABASE_SERVICE_ROLE_KEY`.

### Frontend / build
- `npm run typecheck` pass; `npm run build` pass (includes accept-invite).

### Database
- Migration `lo_security_billing_meta_media` applied to linked Supabase project `kqmuxocbmtydkxdvmypy` (app staging DB). Review before any separate production project.

## External credentials still required (bind in Cursor secrets / Render env)

| Secret | Purpose |
|--------|---------|
| `TOKEN_ENCRYPTION_KEY` | Encrypt Meta tokens at rest |
| `RESEND_API_KEY` / `EMAIL_FROM` | Transactional email |
| `RAZORPAY_KEY_ID` / `RAZORPAY_KEY_SECRET` / `RAZORPAY_WEBHOOK_SECRET` | India checkout + webhooks |
| `STRIPE_SECRET_KEY` / `STRIPE_WEBHOOK_SECRET` | Stripe checkout + webhooks |
| `SUPABASE_SERVICE_ROLE_KEY` / `SUPABASE_STORAGE_BUCKET` | Media uploads |
| `META_WEBHOOK_VERIFY_TOKEN` | Meta hub verify |
| `OPENAI_API_KEY` | AI copilots / images |
| `JWT_SECRET` | Production JWT signing |

## Remaining blockers (not launch-ready)

1. No sandbox payment webhook round-trip verified in this environment (keys not bound yet).
2. No live Meta leadgen + Insights sandbox exercise in this run.
3. Supabase Storage bucket policies / private signed downloads not fully productized.
4. Email domain / Resend production from-address not configured.
5. Full §22 E2E customer journey not executed against staging with real Meta/Razorpay/Stripe sandboxes.
6. Durable notification workers / WhatsApp still incomplete.
7. Spring `api-auth-required` still default false for legacy Thymeleaf cutover — force `true` in production.

## Honest bottom line

**Not commercial launch ready.** Security/billing/email/meta/media foundations are implemented with honest failure modes and automated regression coverage. Activate only after staging credentials are bound and the acceptance journey is run against sandboxes.
