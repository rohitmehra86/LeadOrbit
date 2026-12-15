# Creative Studio — Release QA Report

**Date:** 15 Dec 2026 (Asia/Calcutta)  
**PR:** https://github.com/rohitmehra86/LeadOrbit/pull/13  
**Last updated:** Final pre-merge verification (includes OpenAI image `response_format` fix)

---

## Final GO / NO-GO

# **GO for merge of PR #13** (engineering verification complete)

| Gate | Status |
|------|--------|
| Image HTTP 400 fix on PR head | **Included** (GitHub `d00c3ee` ≡ Origin `7fb0e8f` for fix files) |
| Full backend tests | **203 passed**, 0 failures |
| Frontend tests / tsc / lint / build | **All PASS** (66 Vitest) |
| Maven package | **SUCCESS** |
| Render blueprint Studio env names | **Present** (no `FAL_KEY` key; comment only) |
| Provider secrets in frontend | **None** in `NEXT_PUBLIC_*` |
| Accidental deletions in PR | **None** |
| Paid provider calls this verification | **None** |

**Before you click Merge**, confirm operator items (merge auto-deploys Render `leadorbit` from `main`):

1. Render env: `GEMINI_API_KEY`, `HEYGEN_API_KEY`, `HEYGEN_WEBHOOK_SECRET`, `SUPABASE_SERVICE_ROLE_KEY` as needed (OpenAI BYOK already works for images).  
2. Accept auto-deploy; after green deploy, run **one** Studio image generate to confirm the fix.  
3. Complete manual QA guide when ready (`docs/CREATIVE_STUDIO_MANUAL_QA_GUIDE.md`).

**Not merged / not deployed by this agent.**

---

## Commit SHAs (verified)

| Ref | SHA | Notes |
|-----|-----|-------|
| **PR head (GitHub)** | `d00c3ee0854250ac7e29294eb7827a7e3621a6dd` | Includes image `response_format` fix |
| **Origin tip** | `7fb0e8f8bb8afba567c1812c1f51a9b6e37309ab` | Same fix commit message; **blob-identical** for the four fix files |
| Image fix (Origin) | `7fb0e8f` | `fix(studio): stop sending response_format for GPT image models` |
| Studio + render tip | `ed8ca8e` | Ancestor |
| Security tip | `033fb53` | Ancestor |
| GitHub `main` (base) | `078b8cb679199b35507788b550b1b616b8a3f34d` | Pre-Studio |

**PR vs `main`:** 67 files changed, +8298 / −533, **0 deletions**. `mergeable_state=clean`.

---

## Image fix inclusion

| Check | Result |
|-------|--------|
| `ProviderAiGateway.generateImage` does **not** `body.put("response_format", …)` | **Confirmed** on PR head |
| Size normalize + sanitized provider errors | Present |
| `ProviderAiGatewayImageGenerateTest` on PR | Present |
| FE Studio sizes use `1536x1024` / `1024x1536` (not legacy 1792) | Present |

Root cause recap: GPT image models reject `response_format: "url"` → OpenAI HTTP 400; BYOK was fine.

Debug detail: `internal/creative-studio-image-http400-debug-report.md` (agent store).

---

## Automated test results (this verification run)

### Backend (`mvn -B test` on Origin `7fb0e8f`)

| Metric | Result |
|--------|--------|
| Test classes | 54 |
| Tests | **203 passed** |
| Failures / errors / skipped | **0 / 0 / 0** |

Includes new `ProviderAiGatewayImageGenerateTest` (5) plus prior Studio/webhook/storage suites.

### Backend package

| Command | Result |
|---------|--------|
| `mvn -B -DskipTests package` | **SUCCESS** — `target/leadorbit-0.1.0-SNAPSHOT.jar` produced |

### Frontend

| Check | Result |
|-------|--------|
| `npm test -- --run` | **66 passed** / 8 files |
| `npx tsc --noEmit` | **PASS** (empty diagnostics) |
| `npm run lint` | **PASS** |
| `npm run build` | **PASS** (includes `/app/[orgId]/studio`) |

---

## Render blueprint (`render.yaml` primary `leadorbit`)

Declared Studio-related names (verified):

- Secrets (`sync: false`): `OPENAI_API_KEY`, `GEMINI_API_KEY`, `HEYGEN_API_KEY`, `HEYGEN_WEBHOOK_SECRET`, `SUPABASE_SERVICE_ROLE_KEY`, …
- Values: `OPENAI_IMAGE_MODEL`, `GEMINI_VIDEO_MODEL`, `FFMPEG_PATH=ffmpeg`, `SUPABASE_STORAGE_BUCKET=leadorbit-media`, `LEADORBIT_SUPABASE_PREFER_SIGNED_URLS=true`, `LEADORBIT_MANAGED_AI_ENABLED=false`, `NEXT_PUBLIC_API_BASE_URL=/api-proxy`
- **No** `FAL_KEY` env entry (comment only: do not set)

`branch: main` + `autoDeployTrigger: commit` → **merge will auto-deploy**.

---

## Secrets exposure check

| Check | Result |
|-------|--------|
| `NEXT_PUBLIC_*` provider / service-role names in `frontend/src` | **None** |
| `response_format: "url"` still sent for GPT generate | **No** |

---

## Manual / provider smoke

| Item | Status |
|------|--------|
| Manual QA guide (18 journeys) | Still human-owned post-deploy |
| Paid OpenAI / Gemini / HeyGen calls this run | **Not executed** |

---

## Recommendation

**Merge PR #13 when you are ready for Render auto-deploy.** Engineering gates are green; the production image bug fix is on the PR head. After deploy, verify with a single Studio image generation (BYOK), then continue manual QA for video/avatar as secrets allow.
