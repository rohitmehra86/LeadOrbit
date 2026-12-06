# LeadOrbit — Staging Test Guide (Final QA Prep)

**Updated:** 6 Dec 2026, 10:12 PM Asia/Calcutta  
**Feature branch (Origin):** `cursor/ultimate-ai-platform-8bda`  
**Implementation freeze SHA (Origin):** `4b62d25d527a1818b3261540080967fa93fc4bfb`  
**Origin tip (includes docs after freeze):** `7a9c06800152b5748497b65a84d462b8f94c7082` (+ this docs commit)  
**Feature development:** **FROZEN** until manual QA feedback

Do not merge to `main`, deploy to production, or delete live customer data.  
Do not activate Meta campaigns during staging QA.

---

## Can you begin testing?

| Mode | Can begin? | Notes |
|------|------------|-------|
| **Live Render host** `https://leadorbit-tsaf.onrender.com` | **Partial only** | Auth, properties, Meta status, dashboard work. Creative Studio, AI BYOK, marketing-analytics, notifications return **404**. Host tracks GitHub **`main`**, not the freeze SHA. |
| **Local run of this branch** | **Yes** | Verified 2026-12-06 against jar built from Origin tip (contains freeze `4b62d25`). |
| **Separate Render staging service** | **Prepared, not live** | GitHub branch synced; `leadorbit-staging` added to `render.yaml`. Service **not** created/deployed (no Render API key in this environment). |

**Staging is NOT claimed updated on Render.** Deployed SHA on `leadorbit-tsaf` was **not** confirmed as `4b62d25` (and authenticated probes prove branch APIs are absent).

---

## 1. Deployment mismatch — findings (2026-12-06)

### 1.1 What Render is running today

| Item | Value |
|------|--------|
| Host inspected | `https://leadorbit-tsaf.onrender.com` |
| Config source | Repo `render.yaml` → service `leadorbit`, **`branch: main`**, root Docker |
| GitHub `main` tip (feeds Render auto-deploy) | `f01bfadccfd9ad57fac896d807c41d11ecf71523` — `fix(crm): stage update SQL error… (#11)` |
| Render API / dashboard commit SHA | **Unavailable** — `RENDER_API_KEY` not present; cannot read deploy history via API |
| Health | `GET /api/v1/health` → `db=up`, profile `supabase` |
| Auth gate | Unauthenticated org APIs → **401** |

### 1.2 Authenticated live probe (new disposable org)

Register body must use `organizationName` (not `orgName`).

| Route | Live HTTP |
|-------|-----------|
| `GET /api/v1/auth/me` | **200** |
| `GET …/properties` | **200** |
| `GET …/meta/status` | **200** |
| `GET …/creative-studio/assets` | **404** |
| `GET …/ai/status` | **404** |
| `GET …/marketing-analytics` | **404** |
| `GET …/notifications` | **404** |

**Verdict:** live host is an older/partial build relative to freeze `4b62d25`. Production service was **not** retargeted.

### 1.3 Separate staging preparation (done)

| Step | Result |
|------|--------|
| Do not merge to `main` / do not change production | **Honored** |
| Sync feature branch to GitHub (Render’s git source) | **Done** — `https://github.com/rohitmehra86/LeadOrbit/tree/cursor/ultimate-ai-platform-8bda` |
| GitHub branch tip after content sync | `376b73e66aa7015c86b90ce8d14fbd45e70bdded` (MCP `push_files` rewrite of Origin content through docs + `render.yaml`; **not** byte-identical Origin SHA) |
| Origin freeze content included | Controllers/migrations/UI from `4b62d25` + later docs commits |
| `render.yaml` staging service | Added **`leadorbit-staging`** on branch `cursor/ultimate-ai-platform-8bda` (production `leadorbit` stays `main`) |
| Render staging deploy | **Blocked** — needs dashboard Blueprint/manual create or `RENDER_API_KEY` |

### 1.4 How to finish Render staging (human / with API key)

1. In Render: **New Web Service** (or Blueprint sync) named **`leadorbit-staging`** (not `leadorbit-tsaf`).  
2. Repo: `rohitmehra86/LeadOrbit`, branch: **`cursor/ultimate-ai-platform-8bda`**, root Dockerfile.  
3. Copy env var **names** from §2 (set values in dashboard; do not commit).  
4. Deploy → confirm dashboard **Commit** equals GitHub tip of that branch (or re-sync Origin SHA via real `git push --force-with-lease` if exact Origin hashes are required).  
5. Point staging frontend `NEXT_PUBLIC_API_BASE_URL=/api-proxy` (combined image) or the staging host.  
6. Re-run §10 smoke; only then mark staging SHA verified.

---

## 2. Exact commit & URLs

| Item | Value |
|------|--------|
| Implementation freeze SHA (Origin) | `4b62d25d527a1818b3261540080967fa93fc4bfb` |
| GitHub staging branch tip (synced content) | `376b73e66aa7015c86b90ce8d14fbd45e70bdded` |
| Production-like live host (do not treat as freeze) | `https://leadorbit-tsaf.onrender.com` |
| Planned staging service name | `leadorbit-staging` (not created yet) |
| Local staging backend (verified this run) | `http://127.0.0.1:45219` |
| Local staging frontend (verified this run) | `http://127.0.0.1:35219` → `NEXT_PUBLIC_API_BASE_URL=http://127.0.0.1:45219` |
| Supabase project | `kqmuxocbmtydkxdvmypy` |

---

## 3. Environment variables (names only — no secret values)

### Required for staging backend (Render `leadorbit-staging`)

| Variable | Purpose |
|----------|---------|
| `SPRING_PROFILES_ACTIVE` | `supabase` |
| `PORT` | Public Next port (Render sets; blueprint `8080`) |
| `SPRING_PORT` | Internal Spring (`8081` in Docker) |
| `DATABASE_URL` | Supabase pooler JDBC |
| `DATABASE_USERNAME` | `postgres.<project-ref>` |
| `DATABASE_PASSWORD` | Dashboard secret |
| `JWT_SECRET` | ≥32 chars |
| `API_AUTH_REQUIRED` | `true` |
| `APP_URL` / `FRONTEND_URL` / `CORS_ALLOWED_ORIGINS` | Staging host origins |
| `SUPABASE_URL` / `SUPABASE_ANON_KEY` / `SUPABASE_SERVICE_ROLE_KEY` | Project + Storage |
| `SUPABASE_STORAGE_BUCKET` | `leadorbit-media` |
| `TOKEN_ENCRYPTION_KEY` | Meta token AES-GCM (≠ JWT) |
| `META_ADS_APP_ID` / `META_ADS_APP_SECRET` / `META_ADS_LOGIN_CONFIG_ID` | Platform Meta app |
| `META_ADS_OAUTH_REDIRECT_URI` | `https://<staging-host>/api/v1/meta/oauth/callback` |
| `META_WEBHOOK_VERIFY_TOKEN` | Leadgen verify |
| `META_ADS_DEMO_MODE` | `false` on shared staging |
| `META_ADS_ALLOW_ENV_FALLBACK` | `false` |
| `LEADORBIT_MANAGED_AI_ENABLED` | `false` unless billing entitlements live |
| `OPENAI_API_KEY` | Optional platform key (still gated by managed flag) |
| `AI_JOBS_POLL_MS` | Optional; default `3000` |
| `NEXT_PUBLIC_API_BASE_URL` | `/api-proxy` for combined Docker |

### Frontend (split service, if used)

| Variable | Purpose |
|----------|---------|
| `NEXT_PUBLIC_API_BASE_URL` | Staging backend /api base |
| `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` | Maps QA |
| `API_PROXY_TARGET` | Dev rewrite target |

### Cursor app secret bindings (names)

**Have personal values bound:** `APP_URL`, `DATABASE_PASSWORD`, `META_ADS_APP_ID`, `META_ADS_APP_SECRET`, `META_ADS_LOGIN_CONFIG_ID`, `META_ADS_OAUTH_REDIRECT_URI`, `SUPABASE_ANON_KEY`

**Bound as names; value not confirmed in this VM:** `JWT_SECRET`, `TOKEN_ENCRYPTION_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_STORAGE_BUCKET`, `META_WEBHOOK_VERIFY_TOKEN`, `OPENAI_API_KEY`, billing/email keys

**Missing for Maps QA:** `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY`

---

## 4. Backend build, migrations, worker

| Check | Result |
|-------|--------|
| `mvn -DskipTests package` (this run) | **BUILD SUCCESS** — jar contains `CreativeStudioApiController`, `AiProviderApiController`, `MarketingAnalyticsApiController`, `NotificationApiController` |
| Startup (local profile, port `45219`) | **Started** `LeadOrbitApplication` ~3s; `/livez` + `/api/v1/health` OK |
| Supabase migrations | **Applied** through `property_notifications_meta` / AI credential & jobs tables (`list_migrations` 2026-12-06) |
| Tables present | `lo_ai_credentials`, `lo_ai_jobs`, `lo_notifications`, `lo_notification_prefs`, `lo_creative_*`, etc. |
| AI worker | In-process `@Scheduled` on `AiJobProcessor` (`leadorbit.ai.jobs.poll-ms` / `AI_JOBS_POLL_MS`); **no separate worker service** |
| Frontend → backend | Local FE `35219` with `NEXT_PUBLIC_API_BASE_URL=http://127.0.0.1:45219`; `/` and `/login` **200** |

---

## 5. Local freeze smoke (routes must not 404)

Jar built from current Origin branch (includes `4b62d25`). Auth used `organizationName`.

| Check | Result |
|-------|--------|
| Health | **200** |
| Register / me | **200** |
| Properties list | **200** |
| Creative Studio assets | **Routed** (H2 schema gap → 500 on incomplete local schema; **not 404**) |
| AI status / credentials | **200** |
| AI usage | Routed (H2 grammar gap → 500; **not 404**) |
| Marketing analytics | **200** |
| Notifications | **200** |
| Meta status | **200** |
| Cross-org properties / studio / AI / analytics / notifications | **403** |

H2 local schema is not full Supabase parity; use supabase profile or Render staging for Storage/AI job persistence. Route presence and tenant isolation are verified.

---

## 6. Authentication & security

| Check | Live | Local freeze jar |
|-------|------|------------------|
| Unauthenticated API | 401 | 401 |
| Register / login / me | 200 (with `organizationName`) | 200 |
| Cross-tenant | previously 403 on properties | **403** on properties, studio, AI, analytics, notifications |
| Meta activate | not run (do not activate) | not run |

Automated: `AuthTenantIsolationTest` on branch.

---

## 7. Integration smoke status

Unchanged: Maps / BYOK providers / Storage upload / Meta Graph create-activate / Stripe / Razorpay **not** claimed verified with live provider calls. Meta campaigns **not** activated.

---

## 8. Rate limiting

In-memory per JVM — OK for single-instance staging only.

---

## 9. Quality suite (prior prep; still the freeze baseline)

| Command | Result |
|---------|--------|
| `cd backend && mvn test` | Pass (prior freeze prep) |
| `cd backend && mvn -DskipTests package` | Pass (this run) |
| Frontend typecheck / lint / build | Pass (prior freeze prep) |

---

## 10. Manual QA checklist

Use a **new email** each full run. Prefer **local branch** or future **`leadorbit-staging`** for steps marked ★ (404 on `leadorbit-tsaf`).

1. Registration — account + org; JWT stored.  
2. Organization — name visible; owner role.  
3. Property creation — card + detail save.  
4. AI provider setup ★ — masked key; test OK.  
5. Creative generation ★ — variants; no invented amenities.  
6. Image upload ★ — Storage URL; needs service role.  
7. Campaign creation — draft/plan; validation.  
8. Map targeting ★ — needs Maps key.  
9. Draft persistence ★ — restore wizard.  
10. Meta campaign creation — **PAUSED** only.  
11. Explicit activation ★ — confirm dialog; **skip unless explicitly approved**.  
12. Pause / resume ★.  
13. Lead ingestion — landing form → CRM.  
14. CRM assignment — stage/notes.  
15. Notifications ★.  
16. Analytics ★ — never fabricate Meta metrics.  
17. Billing — pending until webhook.  
18. Tenant isolation — 403 across orgs.

---

## 11. Remaining blockers

1. **`leadorbit-tsaf` ≠ freeze SHA** — Studio/AI/analytics/notifications **404** on live (reconfirmed authenticated).  
2. **No Render API credentials** — cannot create/deploy `leadorbit-staging` or read live deploy SHA from here.  
3. **GitHub tip SHA ≠ Origin `4b62d25`** — content synced via MCP commits (`376b73e…`); for identical SHAs, push Origin refs with a GitHub-authenticated `git push`.  
4. **`NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` empty** — map QA blocked.  
5. **Provider smokes** (Storage/BYOK/Meta Graph/payments) not executed.  
6. **Shared Supabase** — disposable QA orgs only; do not wipe shared data.  
7. **Do not** retarget production `leadorbit`/`leadorbit-tsaf` to the feature branch.

---

## 12. Local start (full branch QA)

```bash
# Backend (example ports used in this verification)
cd backend
mvn -DskipTests package
SPRING_PROFILES_ACTIVE=local API_AUTH_REQUIRED=true META_ADS_DEMO_MODE=true \
  java -jar target/leadorbit-0.1.0-SNAPSHOT.jar --server.port=45219

# Frontend
cd frontend
NEXT_PUBLIC_API_BASE_URL=http://127.0.0.1:45219 API_PROXY_TARGET=http://127.0.0.1:45219 \
  npm run dev -- -p 35219
```

Open `http://127.0.0.1:35219` and follow §10.

---

## 13. Freeze rules

- No new product features until QA feedback.  
- Bugfixes from QA OK on this branch with clear commits.  
- No production deploy / no merge to `main` without explicit approval.  
- Do not claim Render staging updated until the **deployed commit SHA** is confirmed in the Render dashboard (or API) for **`leadorbit-staging`**.
