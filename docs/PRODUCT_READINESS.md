# LeadOrbit product readiness

**Updated:** 7 Dec 2026, 12:15 AM Asia/Calcutta  
**Render test URL:** `https://leadorbit-tsaf.onrender.com`  
**Meta leadgen subscription:** implemented on `main` (encrypted Page token, `subscribed_apps`, durable webhook lifecycle). Live Graph subscription success is **not** claimed until verified against Meta with real credentials.

## Verdict

**Ready for your manual testing on Render `main`**, including Meta Connect → Page save → leadgen subscription status UI.  

**Not unrestricted production-ready** until you complete live Maps / BYOK / Storage / Meta Graph (including Page `subscribed_apps`) / payment smokes with real credentials and Meta App Review for Instant Forms / `pages_manage_metadata`.

## Customer journey covered

Register → Org → Property → AI BYOK → Creative Studio → Wizard (maps) → PAUSED Meta create → Explicit Activate → Leads → CRM + AI score → Analytics → Billing (webhook-gated) → Team + notifications.

## Pre-merge quality

| Check | Result |
|-------|--------|
| `backend` `mvn test` | Pass (74) including Meta leadgen subscription / webhook lifecycle |
| Frontend typecheck / lint / build | Pass |
| Stale root `src/` removed; aggregator `pom.xml` → `backend/` | Done |
| Supabase migrations (incl. `meta_leadgen_subscription`) | Applied |

## Post-deploy Render smoke (behavioral; 6 Dec 2026)

| Check | Result |
|-------|--------|
| Health / DB | **200** `db=up` |
| Register / me | **200** |
| Property create + list | **200** (after hotfix `e1e4a2a`) |
| Creative Studio assets | **200** (was 404 pre-merge) |
| AI status / credentials | **200** |
| Marketing analytics | **200** |
| Notifications | **200** |
| Meta status | **200** |
| Campaign drafts `/latest` | **200** |
| Cross-org properties / studio / AI | **403** |

Confirm the Render dashboard **Commit** equals GitHub `main` tip `0cc3f44…` (or at least `e1e4a2a…` property hotfix). No Render API key here to read SHA directly.

## Meta leadgen subscription (code complete; live Graph gated)

| Step | Status |
|------|--------|
| OAuth permissions include `pages_manage_metadata` + runtime scope check | Code |
| Encrypted Page access token (`enc:v2:` AAD) | Code + migration |
| `POST/GET …/subscribed_apps` + retry/status APIs | Code |
| UI status + Retry Subscription | Code |
| Webhook RECEIVED→PROCESSING→SUCCEEDED/FAILED/RETRY_PENDING | Code |
| Live Meta confirmation on a customer Page | **Pending your staging smoke** |

Guide: [`docs/META_LEADGEN_SUBSCRIPTION.md`](./META_LEADGEN_SUBSCRIPTION.md).

## Integrations — do not mark verified without live success

Maps, BYOK providers, Storage upload, Meta Graph create/activate/Page subscription, Stripe/Razorpay — **code complete**, credential-gated. Meta campaigns stay **PAUSED** until explicit UI approval.

## Env

See `.env.example` (Render / worker / Vercel / Supabase / Meta / AI / billing). Production/staging: `API_AUTH_REQUIRED=true`, `META_ADS_DEMO_MODE=false`, never put secrets in `NEXT_PUBLIC_*`.
