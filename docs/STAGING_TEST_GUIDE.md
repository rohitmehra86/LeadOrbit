# LeadOrbit — Staging Test Guide (Final QA Prep)

**Prepared:** 6 Dec 2026, 10:15 PM Asia/Calcutta  
**Feature branch:** `cursor/ultimate-ai-platform-8bda`  
**Implementation freeze SHA:** `4b62d25d527a1818b3261540080967fa93fc4bfb`  
**Docs SHA (this guide lineage):** see latest `docs:` commit on the same branch  
**Feature development:** **FROZEN** until manual QA feedback

Do not merge to `main`, deploy to production, or delete live customer data.

---

## Can you begin testing?

| Mode | Can begin? | Notes |
|------|------------|-------|
| **Live Render host** `https://leadorbit-tsaf.onrender.com` | **Partial only** | Auth, properties, campaigns, dashboard, billing work. Branch features (Creative Studio, AI BYOK routes, marketing-analytics, notifications, refined Meta activate API) return **404** — host is **not** running `4b62d25`. |
| **Local run of this branch** | **Yes** | Full journey testable with credentials you supply in env. |
| **Full staging of this branch on Render** | **Not yet** | Requires pointing a Render service at this branch (blueprint tracks `main`). |

**Recommendation:** Start manual QA locally against commit `4b62d25` (or later docs commits). Use the live host only for auth/DB connectivity smoke, not for Studio/analytics/notifications.

---

## 1. Exact commit & URLs

| Item | Value |
|------|--------|
| Implementation SHA | `4b62d25d527a1818b3261540080967fa93fc4bfb` |
| Staging / live combined host | `https://leadorbit-tsaf.onrender.com` (health UP, profile `supabase`) |
| Local frontend | `http://127.0.0.1:34127` |
| Local backend | `http://127.0.0.1:43127` |
| Supabase project | `kqmuxocbmtydkxdvmypy` |

Verified live (2026-12-06):

- `GET /actuator/health` → 200 UP  
- `GET /api/v1/health` → `db=up`, pooler host set, DB user/password set flags true  
- Unauthenticated org APIs → **401**  
- Register + `/auth/me` + create property → **200**  
- Cross-org property list → **403**  
- Branch-only routes on live host → **404** (not deployed)

---

## 2. Environment verification (names only — no secret values)

### Live host (inferred / probed)

| Variable / setting | Status |
|--------------------|--------|
| `SPRING_PROFILES_ACTIVE` | **Verified** `supabase` via health |
| Database URL / user / password | **Verified present** (host + set flags; values not printed) |
| `SUPABASE_URL` | **Verified** matches project URL |
| `API_AUTH_REQUIRED` | **Likely true** (unauth → 401); not exposed on health |
| `JWT_SECRET` | **Unknown** (auth works ⇒ set to something) |
| `TOKEN_ENCRYPTION_KEY` | **Unknown** — not probed |
| `SUPABASE_SERVICE_ROLE_KEY` | **Unknown** — Storage upload not verified on live |
| `SUPABASE_STORAGE_BUCKET` | Bucket `leadorbit-media` **exists** (private) in Supabase |
| `META_ADS_*` / demo mode | Meta `/status` reachable on live; demo flag must be checked in UI/Ads Manager — **not claimed verified** |
| `LEADORBIT_MANAGED_AI_ENABLED` | **Unknown** on live; branch default false |
| `NEXT_PUBLIC_API_BASE_URL` | Depends on how you open the UI (combined host serves Next) |
| `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` | **EMPTY** in local `frontend/.env.local` |
| Stripe / Razorpay | Billing page loads plans on live; live checkout/webhooks **not verified** |

### Cursor app secret bindings (names with values vs bound-without-confirmed-value)

**Have personal values bound:** `APP_URL`, `DATABASE_PASSWORD`, `META_ADS_APP_ID`, `META_ADS_APP_SECRET`, `META_ADS_LOGIN_CONFIG_ID`, `META_ADS_OAUTH_REDIRECT_URI`, `SUPABASE_ANON_KEY`

**Bound as names but no value confirmed in this environment:** `JWT_SECRET`, `TOKEN_ENCRYPTION_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_STORAGE_BUCKET`, `META_WEBHOOK_VERIFY_TOKEN`, `OPENAI_API_KEY`, `EMAIL_FROM`, `RESEND_API_KEY`, `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`, `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`

**Missing for full Maps QA (local):** `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY`

---

## 3. Authentication & security (verified)

| Check | Result |
|-------|--------|
| Unauthenticated API rejected | **Pass** (401) on live |
| Authenticated register/login/me | **Pass** on live |
| Org membership / cross-tenant | **Pass** (403 other org) on live + `AuthTenantIsolationTest` |
| Meta activate permission | Code requires owner/admin/manager + auth; unauth POST → 401 on live |
| Credential list masking | Implemented on branch (last4); **not re-verified** on live (AI routes 404) |
| Storage tenant paths | Org-prefixed paths + private bucket; upload **not smoke-verified** |
| Server-side quotas | `QuotaService` asserts leads/campaigns/AI/users |
| Rate limiting | In-memory only (see §5) |

Automated: `mvn test` including `AuthTenantIsolationTest` (leads, properties, analytics, notifications) — pass on branch.

---

## 4. Integration smoke-test status

| Integration | Status | Notes |
|-------------|--------|-------|
| Google Maps | **Not verified** | Key empty locally; no live Maps smoke |
| OpenRouter | **Not verified** | No BYOK call executed |
| OpenAI | **Not verified** | Platform key may be bound; managed AI should stay false; no live gen |
| Anthropic | **Not verified** | |
| Gemini | **Not verified** | |
| Supabase Storage | **Partial** | Bucket exists; upload/signed URL **not** exercised |
| Meta OAuth / Graph | **Not verified** | Status endpoint exists on live; create/activate not run |
| Meta lead webhooks | **Not verified** | No signed webhook fired |
| Stripe | **Not verified** | |
| Razorpay | **Not verified** | |

Only mark verified after a real successful call during your QA.

---

## 5. Rate limiting (staging limitation)

Current `RateLimitFilter` is **in-memory per JVM**:

- Covers public lead capture + sensitive AI/credential/media/launch POSTs.
- **Not shared across multiple backend instances.**
- Suitable for **single-instance staging** (Render free web).
- For multi-instance production: put an edge limiter (CDN/WAF) in front, or add Redis later.

**Redis is not required for this staging QA.** Setup would need `REDIS_URL` + dependency + docs; deferred until multi-instance is required.

---

## 6. Migrations & worker

| Item | Status |
|------|--------|
| Pending migrations | **None** |
| `leadorbit-media` bucket | Present, private, 15MB |
| AI job worker | In-process `@Scheduled` (`AI_JOBS_POLL_MS`, default 3000); no separate worker dyno |

---

## 7. Quality suite (actual, this prep)

| Command | Result |
|---------|--------|
| `cd backend && mvn test` | Pass |
| `cd frontend && npm run typecheck` | Pass |
| `cd frontend && npm run lint` | Pass (2 pre-existing map hook warnings) |
| `cd frontend && npm run build` | Pass |

---

## 8. Manual QA checklist (exact steps + expected outcomes)

Use a **new email** each full run. Prefer **local branch** for steps marked ★ (missing on live host).

### 1. Registration
- Open app → Start free / Register.  
- **Expect:** account + org created; redirected into app; JWT stored.

### 2. Organization creation
- Register creates first org; Settings/onboarding may add another if supported.  
- **Expect:** org name visible in shell; role owner/admin.

### 3. Property creation
- Properties → add residential/commercial with price, location, optional RERA.  
- **Expect:** card appears; detail page edits save; archive hides from Active.

### 4. AI provider setup ★
- Settings → AI Providers → add BYOK key.  
- **Expect:** masked key only; test/save OK; no raw key in network responses.

### 5. Creative generation ★
- Studio → select property → generate concepts.  
- **Expect:** 3–5 variants; no invented amenities beyond verified facts.

### 6. Image upload ★
- Upload photo / enqueue image job.  
- **Expect:** job progresses; result URL from Storage (needs service role); no base64 in DB.

### 7. Campaign creation
- Wizard or Marketing builder → prepare plan.  
- **Expect:** draft/plan returned; validation errors if incomplete.

### 8. Map targeting ★
- Wizard audience → search, circles, polygons (needs Maps key).  
- **Expect:** GeoJSON persists; coverage summary; polygon conversion needs explicit approve.

### 9. Draft persistence / restoration ★
- Leave wizard mid-flow → return.  
- **Expect:** draft restored without re-entry of prior steps.

### 10. Meta campaign creation
- Approve launch with Meta connected, demo **false**.  
- **Expect:** campaign/ad set/ad **PAUSED**; IDs shown; Housing SAC for RE.

### 11. Explicit activation ★
- Campaigns → Activate → confirm dialog.  
- **Expect:** without confirm → rejected; with confirm → ACTIVE on Meta.

### 12. Pause / resume ★
- Pause then activate again.  
- **Expect:** status updates; Ads Manager matches.

### 13. Lead ingestion
- Submit public landing form.  
- **Expect:** lead in CRM; duplicate merge behavior; webhook path if Instant Form configured.

### 14. CRM assignment
- Assign agent, change stage (drag), add note.  
- **Expect:** persistence; activity timeline.

### 15. Notifications ★
- After lead create.  
- **Expect:** bell unread > 0; mark all read clears.

### 16. Analytics ★
- Reports / Marketing analytics.  
- **Expect:** CRM counts; Meta spend/CTR **Unavailable** until insights; never fabricated.

### 17. Billing
- Open Billing → choose plan.  
- **Expect:** pending until webhook; no paid entitlement from UI alone.

### 18. Tenant isolation
- Two users/orgs.  
- **Expect:** A cannot list B’s properties/leads (403); automated test covers this on branch.

---

## 9. Known blockers

1. **Live host ≠ branch `4b62d25`** — Studio, BYOK APIs, notifications, marketing-analytics missing (404).  
2. **`NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` empty** — live map QA blocked locally.  
3. **Storage upload / BYOK / Meta Graph / payments** not smoke-verified with real calls.  
4. **Shared Supabase** — use disposable QA orgs (created during probes); do not wipe shared tables.  
5. **Render blueprint deploys `main`** — branch needs manual staging service to match freeze SHA.  
6. **In-memory rate limits** — OK for single instance only.

---

## 10. Local start (full branch QA)

```bash
# Backend
cd backend
# Prefer local H2 for isolation OR supabase profile with staging-only org
mvn spring-boot:run

# Frontend
cd frontend
# Set NEXT_PUBLIC_API_BASE_URL=http://127.0.0.1:43127
# Set NEXT_PUBLIC_GOOGLE_MAPS_API_KEY if testing maps
npm run dev
```

Open `http://127.0.0.1:34127` and follow §8.

---

## 11. Freeze rules

- No new product features until QA feedback.  
- Bugfixes from QA OK on this branch with clear commits.  
- No production deploy / no merge to `main` without explicit approval.
