# LeadOrbit product readiness

**Updated:** 6 Dec 2026, 10:30 PM Asia/Calcutta  
**GitHub `main` tip (deploy source):** `e1e4a2a2c052a000e99f143f47334957d50b50b7`  
**Merge into main (squash PR #12):** `84bfc54a5ea0a653c21a8ea1961ac0286e64b586`  
**Origin feature / main tip:** `5bd91e8b64b3b3e983759015ba80fa43a7916674`  
**Render test URL:** `https://leadorbit-tsaf.onrender.com`

## Verdict

**Ready for your manual testing on Render `main`.**  
Core APIs that previously 404’d (Studio, AI, analytics, notifications) return **200** on the live host after merge + property list hotfix.  

**Not unrestricted production-ready** until you complete live Maps / BYOK / Storage / Meta Graph / payment smokes with real credentials and any Meta App Review items you need for lead ads.

## Customer journey covered

Register → Org → Property → AI BYOK → Creative Studio → Wizard (maps) → PAUSED Meta create → Explicit Activate → Leads → CRM + AI score → Analytics → Billing (webhook-gated) → Team + notifications.

## Pre-merge quality

| Check | Result |
|-------|--------|
| `backend` `mvn test` | Pass (57) |
| Frontend typecheck / lint / build | Pass |
| Stale root `src/` removed; aggregator `pom.xml` → `backend/` | Done |
| Supabase migrations (AI/creative/notifications/property) | Applied |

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

Confirm the Render dashboard **Commit** equals GitHub `main` tip `e1e4a2a…` (no Render API key in this environment to read SHA directly).

## Integrations — do not mark verified without live success

Maps, BYOK providers, Storage upload, Meta Graph create/activate, Stripe/Razorpay — **code complete**, credential-gated. Meta campaigns stay **PAUSED** until explicit UI approval.

## Env

See `.env.example` (Render / worker / Vercel / Supabase / Meta / AI / billing). Production/staging: `API_AUTH_REQUIRED=true`, `META_ADS_DEMO_MODE=false`, never put secrets in `NEXT_PUBLIC_*`.
