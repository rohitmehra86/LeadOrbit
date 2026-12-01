# LeadOrbit product readiness (honest assessment)

**Date:** 2026-12-02 (Asia/Calcutta)  
**Branch tip (Origin):** see latest `main` commit after platform expansion push.

## Readiness classification

| Gate | Status |
|------|--------|
| Development complete | **No** — core SaaS slice expanded; many commercial modules incomplete |
| Staging deployed | **Partial** — Render backend live; Next UI may share Docker image / local preview |
| Staging acceptance tests passed | **No** — full E2E journey not automated end-to-end |
| Security validated | **Partial** — JWT/org checks + tenant test; token encryption / email provider / RLS policies incomplete |
| Production deployment verified | **Partial** — API health `db:up`; dual Next UI on Render still operationally fragile |
| Commercial launch ready | **No** |

## Implemented in this expansion

1. **Auth:** register/login/me; password forgot/reset tokens; email verify tokens (dev returns URL — email provider not wired).
2. **Billing foundation:** plans (starter/growth/scale), trial subscription, usage snapshot, checkout **intent only** (`pending_payment` — never fakes payment success).
3. **AI engine:** shared `OpenAiClient`; Campaign Copilot; Sales Copilot; Marketing Analyst; image generation with honest failure.
4. **Frontend:** forgot/reset/verify pages; billing; copilot; sales-copilot; analyst; studio image panel; nav updates.
5. **Database:** `20261202010000_lo_saas_platform_expand.sql` (+ H2 `schema.sql`).

## Existing (pre-expansion) modules still in repo

- Meta OAuth + paused launch, properties CRUD (basic), CRM pipeline stages, creative copy generation, public lead form, dashboard/reports slice, Next monorepo screens.

## External credentials / approvals still required

- `OPENAI_API_KEY` (+ image model access)
- Meta Ads app credentials + housing policy compliance review
- Email delivery (SendGrid/SES/etc.) for verify/reset
- Razorpay and/or Stripe keys + webhooks for real billing
- Supabase Storage for durable media
- WhatsApp Business / telephony providers for omnichannel

## Known limitations (not launch-ready)

- Meta Insights sync / true CPL analytics missing
- Instant Form webhook ingestion incomplete
- Property media gallery / Supabase Storage uploads incomplete
- Invite-by-email acceptance UX incomplete
- Manager role not fully differentiated in all endpoints
- Payment webhooks not implemented
- Notifications / durable workers incomplete
- Full e2e acceptance journey (#22) not fully automated
- Combined Render Docker (Next+Spring) may need ops confirmation

## Test evidence (this slice)

- `cd backend && mvn test` — pass (existing suites including tenant isolation)
- `cd frontend && npm run typecheck` — pass
- `cd frontend && npm run build` — pass
