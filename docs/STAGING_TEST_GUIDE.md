# LeadOrbit — Main / Render Test Guide

**Updated:** 6 Dec 2026, 10:30 PM Asia/Calcutta  

| Item | Value |
|------|--------|
| Test URL | `https://leadorbit-tsaf.onrender.com` |
| GitHub `main` tip | `e1e4a2a2c052a000e99f143f47334957d50b50b7` |
| Squash merge (#12) | `84bfc54a5ea0a653c21a8ea1961ac0286e64b586` |
| PR | https://github.com/rohitmehra86/LeadOrbit/pull/12 (**merged**) |
| Origin tip | `5bd91e8b64b3b3e983759015ba80fa43a7916674` |

Use **`main`** only for QA — not feature branches.

---

## 1. Confirm deploy SHA

In Render → service for `leadorbit-tsaf` → confirm **branch `main`** and **commit `e1e4a2a…`** (or newer hotfix on main).  
If Studio/AI/analytics/notifications 404, the host is not on this main yet.

---

## 2. Verified on live host after merge (API smoke)

Register with JSON field **`organizationName`**.

| Flow | Result |
|------|--------|
| Health / DB | Pass |
| Register / login / me | Pass |
| Property create + list | Pass |
| Creative Studio `/creative-studio/assets` | Pass (200) |
| AI `/ai/status`, `/ai/credentials` | Pass |
| Marketing analytics | Pass |
| Notifications | Pass |
| Meta `/meta/status` | Pass |
| Campaign drafts `/campaign-drafts/latest` | Pass |
| Cross-tenant access | **403** Pass |

Not claimed without live credentials: Maps tiles, BYOK generation, Storage upload, Meta OAuth/Graph create/activate, Stripe/Razorpay webhooks.

---

## 3. Manual journey checklist

1. Open `https://leadorbit-tsaf.onrender.com` → Register.  
2. Add property (name, type, location, price).  
3. Settings → AI Providers → BYOK (needs your key).  
4. Studio → concepts / refine / image job (needs AI + Storage).  
5. Wizard → six steps; drafts via `/campaign-drafts/latest` + `PUT /campaign-drafts`.  
6. Maps → needs `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY`.  
7. Meta Connect → create **PAUSED** campaign only.  
8. Activate only with explicit confirm.  
9. Landing/webhook lead → CRM score → notifications bell.  
10. Reports / analytics → Unavailable Meta metrics until insights.  
11. Billing → pending until signed webhook.  
12. Second org → expect **403** on first org’s APIs.

---

## 4. Env names (no values)

| Area | Vars |
|------|------|
| Render | `SPRING_PROFILES_ACTIVE=supabase`, `API_AUTH_REQUIRED=true`, `JWT_SECRET`, `APP_URL`, `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `DATABASE_*` |
| Worker (same JVM) | `AI_JOBS_POLL_MS` |
| Supabase | `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_STORAGE_BUCKET` |
| Meta | `META_ADS_*`, `TOKEN_ENCRYPTION_KEY`, `META_WEBHOOK_VERIFY_TOKEN`, `META_ADS_DEMO_MODE=false` |
| AI | `LEADORBIT_MANAGED_AI_ENABLED=false`, optional `OPENAI_API_KEY` |
| Billing | `STRIPE_*`, `RAZORPAY_*` |
| Frontend | `NEXT_PUBLIC_API_BASE_URL=/api-proxy`, `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` |

Full template: [`.env.example`](../.env.example).

---

## 5. Remaining blockers

1. Confirm Render dashboard commit SHA visually.  
2. Provide Maps / BYOK / Storage / Meta / payment secrets for full integration smokes.  
3. Meta App Review for Instant Forms / lead ads as required.  
4. In-memory rate limits — single instance only.
