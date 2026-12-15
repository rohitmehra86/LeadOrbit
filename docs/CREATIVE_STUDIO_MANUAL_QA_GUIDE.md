# Creative Studio — Manual QA Guide

**Release tip (Origin):** `ed8ca8e` (includes `033fb53` + `render.yaml` remediation)  
**PR:** https://github.com/rohitmehra86/LeadOrbit/pull/13  
**Production host (after merge/deploy):** https://leadorbit-tsaf.onrender.com  

Use this checklist on a build that actually contains the release (PR merged + Render redeployed, or a staging deploy of the release branch). Do **not** treat the current production image as Studio-ready until GitHub `main` includes this release.

**Rules:** Do not publish Meta ads. Do not paste API keys into tickets. Prefer one controlled image, one video, and one HeyGen avatar test when exercising paid providers.

---

## How to classify AI provider failures

When a job fails, read the UI message and network response (`/api-proxy/...` or `/api/v1/...`) and pick **one** primary category:

| Category | Typical signals | What to do |
|----------|-----------------|------------|
| **API key / configuration** | Message contains `GEMINI_API_KEY`, `OPENAI_API_KEY`, `HEYGEN_API_KEY`, `not configured`, HTTP **503** on webhook, Storage “not configured” | Fix Render env; do not retry paid calls until fixed |
| **Provider error** | Upstream 4xx/5xx from OpenAI/Gemini/HeyGen, “rate limit”, “content policy”, model unavailable | Check provider dashboard; wait/retry once |
| **Backend error** | HTTP 500 from LeadOrbit API, stack in server logs, validation 400 from our controllers | Capture request URL + status + sanitized body |
| **Storage error** | Upload failed, signed URL mint failed, “prefer signed URLs”, HTTP from Supabase Storage | Confirm `SUPABASE_SERVICE_ROLE_KEY` + private bucket |
| **Frontend error** | Browser console exception, blank UI, failed client parse, wrong org route | Capture console + screenshot; hard refresh |

---

## Test case template fields

For every test below, fill:

- **Actual result:**  
- **Pass / Fail:**  
- **Screenshot / evidence:** (path or ticket attachment)  
- **Error category (if fail):** config / provider / backend / storage / frontend  

---

### Test 1 — Login and organization access

**Prerequisites:** Valid user + org membership on the target environment.  
**Steps:**

1. Open the app URL (production or staging).
2. Go to **Login**.
3. Sign in with your test account.
4. Confirm you land in an organization you belong to (dashboard or org picker).

**Expected:** Authenticated session; org context visible; no infinite spinner.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 2 — Creative Studio navigation

**Prerequisites:** Test 1 passed.  
**Steps:**

1. From the app shell, open **Creative Studio** (or `/app/{orgId}/studio`).
2. Confirm tabs/sections: Home / Images / Videos / AI Creator / Library (labels may vary slightly).
3. Click each workspace once.

**Expected:** Each workspace loads without crash; empty states are readable.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 3 — OpenAI image generation

**Prerequisites:** `OPENAI_API_KEY` set on server; org property facts available if required by UI.  
**Steps:**

1. Open **Images** workspace.
2. Enter a short factual prompt (e.g. “Modern 2BHK living room, daylight, no invented amenities”).
3. Click generate **once**.
4. Wait for job completion (poll UI / job status).

**Expected:** Job reaches completed; image preview shown; asset appears for library/approval.  
**Actual result:** (Job ID: ____ Status: ____ Duration: ____)  
**Pass/Fail:**  
**Evidence:**  

---

### Test 4 — Image editing and variations

**Prerequisites:** Test 3 produced an image URL/asset.  
**Steps:**

1. Select the generated image as reference.
2. Enter a mild edit instruction (e.g. “Warmer lighting, keep layout”).
3. Run **edit** once.

**Expected:** New image produced from reference; not a silent copy of the prompt-only path. Failure without reference should be explicit.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 5 — Gemini video generation

**Prerequisites:** `GEMINI_API_KEY` (+ Storage service role). Run **once**.  
**Steps:**

1. Open **Videos**.
2. Enter a short script/prompt and duration/aspect as UI allows.
3. Start generation **once**.
4. Wait for completion (may take minutes).

**Expected:** Completed video with storage-backed URL; no fake “completed” without Gemini. Missing key → clear config error.  
**Actual result:** (Job ID: ____ Model: ____ Duration: ____ Storage: ____)  
**Pass/Fail:**  
**Evidence:**  

---

### Test 6 — HeyGen creator / avatar setup

**Prerequisites:** `HEYGEN_API_KEY`; consent UI; reference photo URL. Run **one** avatar create.  
**Steps:**

1. Open **AI Creator**.
2. Create a creator with display name + reference media + consent accepted.
3. Trigger avatar provisioning **once**.
4. Wait until status is ready (or failed with message).

**Expected:** Provider avatar id stored; retry does not create a second paid avatar blindly.  
**Actual result:** (Creator ID: ____ Status: ____)  
**Pass/Fail:**  
**Evidence:**  

---

### Test 7 — HeyGen presenter video generation

**Prerequisites:** Test 6 ready avatar; script text. Run **once**.  
**Steps:**

1. From AI Creator / presenter flow, enter a short script.
2. Start presenter video **once**.
3. Observe status while polling.

**Expected:** Job progresses; completed video URL or clear failure; usage recorded.  
**Actual result:** (Job ID: ____ Video ID if shown: ____)  
**Pass/Fail:**  
**Evidence:**  

---

### Test 8 — Video status polling

**Prerequisites:** An in-flight video job (Gemini or HeyGen).  
**Steps:**

1. Keep the Studio job/detail UI open.
2. Watch status transitions (queued → processing → completed/failed).
3. Refresh the page mid-job once.

**Expected:** Status remains consistent after refresh; no duplicate success assets from refresh alone.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 9 — Webhook success and failure

**Prerequisites:** `HEYGEN_WEBHOOK_SECRET` set; HeyGen endpoint registered to  
`https://leadorbit-tsaf.onrender.com/api/v1/webhooks/heygen`  
**Steps:**

1. Confirm a presenter job can complete via webhook **or** use HeyGen’s test delivery (if available).
2. Replay the same event id (or resend identical delivery) once.
3. Optionally send a request with a bad `signature` header (from a controlled tool you own).

**Expected:**

- Valid event → `200` and job update (or already completed via poll).
- Duplicate `event_id` → `200 duplicate` / no double asset.
- Bad signature → `401`; missing secret on server → `503`.

**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 10 — Creative Library save, search, preview, download

**Prerequisites:** At least one completed asset.  
**Steps:**

1. Open **Library**.
2. Confirm the asset is listed.
3. Search/filter by type or text if available.
4. Preview the asset.
5. Download or open the media URL.

**Expected:** Preview works; download uses an accessible signed/public URL appropriate for private storage; search returns the asset.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 11 — Approval and rejection workflow

**Prerequisites:** Draft/pending asset in Studio.  
**Steps:**

1. Open the asset detail/actions.
2. **Approve** the asset.
3. Create or pick another asset and **Reject** (with reason if prompted).

**Expected:** Approved assets eligible for campaigns; rejected assets not offered as approved.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 12 — Campaign attachment

**Prerequisites:** Approved Studio asset; existing draft campaign or create flow.  
**Steps:**

1. Attach the approved asset to a campaign creative slot (Studio or Campaigns UI).
2. Save.

**Expected:** Asset linked to campaign; still visible in Library.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 13 — Campaign Wizard handoff

**Prerequisites:** Approved Studio asset.  
**Steps:**

1. From Studio, use **Use in Wizard** / launch creative (or open Wizard and pick Studio asset).
2. Confirm Wizard creative step shows the asset (placement mode preserved if shown).
3. Advance one step without publishing.

**Expected:** Asset appears in Wizard; no console errors; **do not** click Meta publish/activate.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 14 — Supabase Storage upload and signed URL access

**Prerequisites:** `SUPABASE_SERVICE_ROLE_KEY`; private bucket `leadorbit-media`.  
**Steps:**

1. Upload a small JPG via Studio/Wizard creative upload.
2. Confirm object path is under `{orgId}/...`.
3. Open the returned URL in a private/incognito window after waiting past a short TTL if testing expiry (or note signed URL query params).

**Expected:** Upload succeeds; URL works while valid; bucket remains private (anonymous list/public browse fails).  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 15 — Cross-organization access denial

**Prerequisites:** Two orgs (A and B) or a teammate account in another org; a media path from org A.  
**Steps:**

1. While authenticated as org B, attempt to open org A Studio URL (`/app/{orgA}/studio`).
2. If you have an org A storage path, attempt API download/preview endpoints as org B (browser network or authorized client).

**Expected:** Access denied / 403 / redirect — no org A media bytes.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 16 — Usage tracking and provider errors

**Prerequisites:** At least one successful and one failed AI job (failed can be forced with bad prompt policy or temporarily wrong model only in non-prod).  
**Steps:**

1. Open Settings → AI / usage (or Studio usage summary).
2. Confirm successful job increments usage.
3. Trigger a safe failure (e.g. generate with provider key removed only on staging) and confirm error surfaces without crashing UI.

**Expected:** Usage rows present; errors sanitized (no raw secrets).  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 17 — Retry and recovery after failed jobs

**Prerequisites:** A failed job in Studio.  
**Steps:**

1. Open the failed job.
2. Retry once (or create a corrected new job if UI has no retry).
3. For HeyGen avatar, confirm retry does not always bill a second create when provider id already exists.

**Expected:** Recovery path documented by UI; no infinite spinner; idempotent avatar behavior.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

### Test 18 — Mobile and desktop responsive UI

**Prerequisites:** Browser DevTools.  
**Steps:**

1. Desktop ≥1280px: navigate Studio Home → Images → Library.
2. Mobile 390px width: same navigation; open generate forms.
3. Check tabs, buttons, and media previews remain usable (no clipped primary CTA).

**Expected:** Layout usable on both; no horizontal trap for primary actions.  
**Actual result:**  
**Pass/Fail:**  
**Evidence:**  

---

## Sign-off

| Role | Name | Date (Asia/Calcutta) | Result |
|------|------|----------------------|--------|
| Tester |  |  |  |
| Reviewer |  |  |  |
