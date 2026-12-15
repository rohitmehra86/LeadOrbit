# Creative Studio — Release QA Report

**Date:** 15 Dec 2026 (Asia/Calcutta)  
**PR:** https://github.com/rohitmehra86/LeadOrbit/pull/13  
**Last updated:** PR #13 pre-merge review (this revision)

**Recommendation:** **NO-GO for production merge** until operator secrets are confirmed and a post-deploy manual QA window is accepted. Code content on the PR head is complete and security review of the diff found no merge-blocking defects in the fail-closed provider / tenant / webhook paths.

---

## Commit SHAs (verified)

| Ref | SHA | Notes |
|-----|-----|-------|
| **PR head (GitHub)** | `4fb008617a7ba3df8ec2901d0751932d41d05188` | Current head of `cursor/creative-studio-production-release-8bda` |
| **Origin tip** | `2a2ab280920cc64d6a227293735129837b5057f4` | Same branch on Origin (includes QA docs after Studio tip) |
| Studio + render tip | `ed8ca8ef60134b16faefbfd7718a6d980a741fb5` | Ancestor of Origin tip; includes `render.yaml` remediation |
| Security tip | `033fb53c275eec5efc92f25adf20cb2de1b825cf` | Ancestor of Origin tip — present |
| GitHub `main` (PR base) | `078b8cb679199b35507788b550b1b616b8a3f34d` | Pre-Studio; what Render builds today |
| Prior report GitHub tip | `e3cc5cad…` | **Stale** — superseded by docs sync commits ending at `4fb0086` |

### SHA mismatch explanation

- **Commit SHAs differ** between GitHub PR head (`4fb0086`) and Origin tip (`2a2ab28`) because the GitHub branch was created via Contents API sync commits, not a `git push` of the Origin DAG.
- **File content does not differ** for the intended release: all **66** paths in `git diff main...Origin` have **identical blob SHAs** on PR head `4fb0086` and Origin `2a2ab28` (`ok=66 mismatch=0 missing=0`).
- The earlier report line that pinned GitHub tip at `e3cc5cad` was correct only before the QA docs were pushed; use **`4fb0086`** as the verified PR head going forward.

### Files / commits

| Check | Result |
|-------|--------|
| PR `changed_files` | **66** (matches intended release path count) |
| Four Creative Studio migrations on PR head | **Present** |
| `render.yaml` declares `GEMINI_API_KEY` / HeyGen / Storage / `/api-proxy` | **Present** |
| Lost files vs Origin | **None** |
| GitHub-only commits on `main` not in release | **None** (`behind_by: 0`) |
| Existing GitHub branch `cursor/creative-studio-upgrade-8bda` | **Not overwritten** |

---

## PR URL

https://github.com/rohitmehra86/LeadOrbit/pull/13  

- State: **open**, `mergeable=true`, `mergeable_state=clean`  
- **Not merged** (per instructions).

---

## GitHub Actions & branch protection

| Check | Result |
|-------|--------|
| Workflows in repo (`.github/workflows`) | **None** |
| Check runs on PR head `4fb0086` | **0** |
| Combined commit status | **pending** with **0** statuses (no CI configured) |
| Branch protection on `main` | **`protected: false`**; required status checks **off** |

**Implication:** Merge will not be gated by CI. Rely on the local automated results below + human review. This is a process risk, not a code defect.

---

## Render auto-deploy on merge

| Check | Result |
|-------|--------|
| Primary service | `leadorbit` → `leadorbit-tsaf.onrender.com` |
| Blueprint `branch` | **`main`** |
| `autoDeployTrigger` | **`commit`** |

**Yes — merging this PR into GitHub `main` will trigger an automatic Render deploy** of the combined Docker image (assuming the live Render service remains connected to this GitHub repo/`main`, which matches `docs/DEPLOY_RENDER.md` and prior production behavior).

---

## Automated test results (executed on Origin; content ≡ PR head)

### Frontend

| Check | Result |
|-------|--------|
| Vitest | **PASS — 66 tests / 8 files** |
| `tsc --noEmit` | **PASS** |
| `npm run build` | **PASS** |
| eslint | **PASS** |

### Backend

| Check | Result |
|-------|--------|
| `mvn test` | **PASS — 198 tests, 0 failures** |
| `mvn -DskipTests package` | **BUILD SUCCESS** |

### Security-focused suites (subset)

| Test class | Result |
|------------|--------|
| `HeyGenWebhookControllerTest` (sig reject + dedupe) | PASS (2) |
| `SupabaseStorageServiceTest` | PASS (8) |
| `CreativeStudioHardeningTest` | PASS (4) |
| `AiCreatorRevokeTest` / `AiUsageAccountingTest` / `StudioWizardBridgeTest` | PASS |

---

## Diff security review (PR #13)

Reviewed against Origin/PR-head sources (content-identical). Findings:

| Area | Assessment |
|------|------------|
| **Tenant isolation** | Studio APIs under `/api/v1/orgs/{orgId}/…` call `access.requireMembership` / `requireMinRole`. Storage uses `orgId/` prefixes + `assertOrgPath` / `downloadForOrg` / `createSignedUrlForOrg`. Creator reference paths must start with `orgId/`. **OK** |
| **AuthZ** | Approve / attach / wizard export / creator mutate require **MANAGER**. Membership required for generate/list. Webhook path is `permitAll` by design (auth = HMAC). **OK** |
| **Provider keys** | Server-only via `application.yml` / env. Controllers refuse Gemini/HeyGen/OpenAI paths when not configured. No `NEXT_PUBLIC_*` provider or service-role keys. **Do not set `FAL_KEY`**. **OK** |
| **Webhook signatures** | Blank `HEYGEN_WEBHOOK_SECRET` → **503**. Missing sig → 400; bad sig → 401. HMAC-SHA256 hex + `MessageDigest.isEqual`. Event dedupe on `event_id`. **OK** |
| **Signed URLs** | `LEADORBIT_SUPABASE_PREFER_SIGNED_URLS` default true; fail closed when prefer-signed and mint fails. Private bucket assumed. **OK** |
| **Retry / idempotency** | HeyGen avatar/video jobs checkpoint provider IDs via `markPartialResult` and reuse on retry (no blind second paid create). Webhook vs poll race: `markCompleted` no-ops if already terminal. **OK** |
| **No mocked production success** | Gemini/HeyGen/OpenAI refuse to invent completed media without keys/upstream results. Image edit refuses prompt-only without reference URL. **OK** |
| **Wizard handoff** | `StudioWizardBridge.importApprovedAsset` requires status **`approved`**; `CampaignWizardService` can import via `studioAssetId`. **OK** |

No code change requested from this review for the above paths.

---

## Manual test checklist

Guide: [`docs/CREATIVE_STUDIO_MANUAL_QA_GUIDE.md`](./CREATIVE_STUDIO_MANUAL_QA_GUIDE.md) (18 journeys).

| # | Journey | Status |
|---|---------|--------|
| 1–18 | All journeys | **Not executed** — needs browser on a release-bearing deploy |

---

## Provider test results

| Provider | Status | Notes |
|----------|--------|-------|
| OpenAI / Gemini / HeyGen | **NOT RUN** | Instruction: no paid calls; live Render still on `078b8cb` |

---

## Blockers automated tests did **not** cover

1. **Live Render dashboard secrets** for `GEMINI_API_KEY`, `HEYGEN_API_KEY`, `HEYGEN_WEBHOOK_SECRET`, `OPENAI_API_KEY`, `SUPABASE_SERVICE_ROLE_KEY` — not readable/verified live this session.  
2. **End-to-end manual QA** (18 journeys) on production UI.  
3. **Real provider smoke** (one image / one video / one avatar) after deploy.  
4. **HeyGen webhook registration** against `https://leadorbit-tsaf.onrender.com/api/v1/webhooks/heygen`.  
5. **No GitHub Actions** — PR has zero CI status checks.  
6. **No branch protection** on `main` — merge is a single click with no required reviews/checks.  
7. Known product caveat: server `upload()` 15 MB / no `video/quicktime` vs direct-upload 50 MB + MOV — large MOV must use direct upload.

---

## Known limitations

1. GitHub history ≠ Origin DAG (content-matched sync commits).  
2. Free Render cold starts ~20–30s.  
3. Merging will auto-deploy; missing AI secrets → Studio features fail closed (safe) but product looks broken until keys are set.

---

## GO / NO-GO

# **NO-GO for production merge right now**

**Why not GO yet**

- Operator secrets + HeyGen webhook registration not confirmed.  
- Manual QA / paid provider smoke not done.  
- No CI or branch protection to catch regressions on merge.

**What is ready**

- PR head **`4fb0086`** file tree ≡ Origin **`2a2ab28`** for all **66** release paths.  
- Local automated FE/BE tests green; security-sensitive diff review **PASS**.  
- Render **will** auto-deploy on merge to `main` (`autoDeployTrigger: commit`).

**Minimum to flip to GO (human)**

1. Confirm Render `leadorbit` env secrets (names above).  
2. Accept that merge auto-deploys with no CI gate.  
3. Merge PR #13 deliberately; wait for Render.  
4. Run manual guide + one controlled provider smoke each; register HeyGen webhook.
