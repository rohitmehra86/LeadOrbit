# LeadOrbit — Main / Render Test Guide

**Updated:** 6 Dec 2026, 10:30 PM Asia/Calcutta  

| Item | Value |
|------|--------|
| Test URL | `https://leadorbit-tsaf.onrender.com` |
| GitHub `main` tip | `0cc3f44a2b9282cc351a31e6cfc15064639f8cca` |
| Squash merge (#12) | `84bfc54a5ea0a653c21a8ea1961ac0286e64b586` |
| Property hotfix | `e1e4a2a2c052a000e99f143f47334957d50b50b7` |
| PR | https://github.com/rohitmehra86/LeadOrbit/pull/12 (**merged**) |
| Origin `main` tip | `d3af1c7c651132162b1ac4d5928bc54cd4bb30fe` |

Use **`main`** only for QA — not feature branches.

---

## 1. Confirm deploy SHA

In Render → service for `leadorbit-tsaf` → confirm **branch `main`** and **commit ≥ `e1e4a2a…`** (ideally `0cc3f44…`).  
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
6. Maps / Audience → needs `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` baked at Docker build. Verify: Places typeahead, multiple radii (drag center + resize), Terra Draw polygon, Esc cancel, Fit all, draft restore after refresh, Review polygon conversion checkbox. See [`AUDIENCE_MAP_TARGETING.md`](./AUDIENCE_MAP_TARGETING.md).  
7. Meta Connect → select Page → save. Confirm UI shows **Leadgen subscription** (Subscribing → Subscribed, or Failed / Reauthorization required).  
8. If Failed: **Retry Subscription**. If Reauthorization required: reconnect Meta with `pages_manage_metadata` / `leads_retrieval`, then retry.  
9. Confirm **Lead integration ready = Yes** only when Subscribed (do not treat Connected alone as lead-ready).  
10. Live verify in Graph API Explorer / curl: `GET /{page-id}/subscribed_apps` shows LeadOrbit app + `leadgen` (do not claim success from UI alone).  
11. Meta campaign create stays **PAUSED** until explicit Activate.  
12. Instant Form / webhook lead → CRM + notification; duplicate delivery must not duplicate CRM rows.  
13. Reports / analytics → Unavailable Meta metrics until insights.  
14. Billing → pending until signed webhook.  
15. Second org → expect **403** on first org’s APIs.  

Details: [`META_LEADGEN_SUBSCRIPTION.md`](./META_LEADGEN_SUBSCRIPTION.md).

---

## 4. Env names (no values)

| Area | Vars |
|------|------|
| Render | `SPRING_PROFILES_ACTIVE=supabase`, `API_AUTH_REQUIRED=true`, `JWT_SECRET`, `APP_URL`, `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `DATABASE_*` |
| Worker (same JVM) | `AI_JOBS_POLL_MS` |
| Supabase | `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_STORAGE_BUCKET` |
| Meta | `META_ADS_*`, `TOKEN_ENCRYPTION_KEY`, `META_WEBHOOK_VERIFY_TOKEN`, `META_ADS_DEMO_MODE=false`, optional `META_LEADGEN_POLL_MS` / `META_LEADGEN_ABANDONED_SECONDS` |
| AI | `LEADORBIT_MANAGED_AI_ENABLED=false`, optional `OPENAI_API_KEY` |
| Billing | `STRIPE_*`, `RAZORPAY_*` |
| Frontend | `NEXT_PUBLIC_API_BASE_URL=/api-proxy`, `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` |

Full template: [`.env.example`](../.env.example).

---

## 5. Remaining blockers

1. Confirm Render dashboard commit SHA visually.  
2. Provide Maps / BYOK / Storage / Meta / payment secrets for full integration smokes.  
3. Meta App Review for Instant Forms / lead ads / `pages_manage_metadata` as required.  
4. Live Page `subscribed_apps` confirmation on staging (never fabricate Graph success).  
5. In-memory rate limits — single instance only.
