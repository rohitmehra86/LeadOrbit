# LeadOrbit — Staging / Main Test Guide

**Updated:** 6 Dec 2026, 10:45 PM Asia/Calcutta  
**Test target after merge:** GitHub **`main`** deployed on Render  
**Primary URL:** `https://leadorbit-tsaf.onrender.com`  
**Implementation content:** Origin freeze `4b62d25` + platform commits on `cursor/ultimate-ai-platform-8bda`

Do not wipe shared Supabase customer-like data. Do not treat mocked AI/Meta/payment calls as live verification.

---

## 1. Pre-merge verification (completed in this pass)

| Check | Result |
|-------|--------|
| Backend `mvn test` | Pass (57) |
| Frontend typecheck / lint / build | Pass |
| Stale root `src/` removed; root `pom.xml` aggregates `backend/` | Done |
| Supabase migrations through property/notifications/AI | Applied |
| AI worker | In-process `@Scheduled` (`AI_JOBS_POLL_MS`) |
| Local freeze smoke (Studio/AI/analytics/notifications routed; cross-org 403) | Pass |

---

## 2. After merge — confirm Render deploy

1. Open Render → service that serves `leadorbit-tsaf.onrender.com`.  
2. Confirm **branch = `main`** and **deployed commit SHA = GitHub `main` HEAD** (merge commit).  
3. Env (names only): see `.env.example` — especially `API_AUTH_REQUIRED=true`, `SPRING_PROFILES_ACTIVE=supabase`, DB + Supabase + Meta + `TOKEN_ENCRYPTION_KEY`.  
4. Health: `GET /api/v1/health` → `db=up`; `GET /livez` → ok; `GET /actuator/health` → UP.

If Studio/AI/analytics/notifications still **404**, the host is **not** on the merge SHA — do not continue journey QA until SHA matches.

---

## 3. Manual journey (exact)

Use a **new email** each full run. Register body field: **`organizationName`**.

1. **Health / DB** — `/api/v1/health` shows supabase + db up.  
2. **Register / login / me** — JWT; org in shell.  
3. **Property CRUD** — create with `name` (and type/location); edit; archive.  
4. **AI providers** — Settings → AI; save BYOK; list shows masked key only.  
5. **Creative Studio** — concepts + refine; enqueue image job; poll job (needs Storage + provider).  
6. **Storage upload** — media API; signed URL; org-prefixed path.  
7. **Campaign wizard** — six steps; draft restore after refresh.  
8. **Maps** — needs `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY`; else SVG editor still saves GeoJSON.  
9. **Meta OAuth** — Connect; pick assets; demo mode must be **false** for real Graph.  
10. **PAUSED create** — launch plan creates paused campaign only.  
11. **Activate / pause** — confirm dialog required; Ads Manager matches; **do not skip approval**.  
12. **Lead webhook / landing** — lead appears in CRM; dedup behavior.  
13. **CRM + AI score** — assign, stage drag, score labeled.  
14. **Notifications** — bell unread after lead.  
15. **Analytics** — CRM counts; Meta metrics Unavailable until insights.  
16. **Billing** — checkout pending until signed webhook.  
17. **Cross-tenant** — org B APIs → **403**.

---

## 4. Environment checklist (names)

| Area | Variables |
|------|-----------|
| Render combined | `SPRING_PROFILES_ACTIVE`, `API_AUTH_REQUIRED`, `JWT_SECRET`, `APP_URL`, `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `DATABASE_*`, `JAVA_TOOL_OPTIONS` |
| Worker (same process) | `AI_JOBS_POLL_MS`, AI/Meta keys above |
| Supabase | `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_STORAGE_BUCKET` |
| Meta | `META_ADS_APP_ID/SECRET`, `META_ADS_LOGIN_CONFIG_ID`, `META_ADS_OAUTH_REDIRECT_URI`, `META_WEBHOOK_VERIFY_TOKEN`, `META_ADS_DEMO_MODE=false`, `TOKEN_ENCRYPTION_KEY` |
| AI | `LEADORBIT_MANAGED_AI_ENABLED`, optional `OPENAI_API_KEY`, BYOK via UI |
| Billing | `STRIPE_*`, `RAZORPAY_*` |
| Frontend public | `NEXT_PUBLIC_API_BASE_URL` (`/api-proxy` on combined), `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` |

Never put backend secrets in `NEXT_PUBLIC_*`.

---

## 5. Integration honesty

| Integration | Mark verified only if |
|-------------|------------------------|
| Maps | Map tiles + draw persist with real key |
| BYOK / image gen | Real provider HTTP success |
| Storage | Upload + signed GET |
| Meta | OAuth + PAUSED create IDs in Ads Manager |
| Activate | Explicit confirm → ACTIVE |
| Stripe/Razorpay | Signed webhook flips entitlement |

---

## 6. Known blockers for full production

1. Missing browser Maps key / BYOK keys / Storage service role / payment secrets in some environments.  
2. Meta App Review for lead ads.  
3. In-memory rate limits — single instance only.  
4. Confirm Render deployed SHA after every promote.
