# Meta OAuth production readiness

**Date:** 2026-12-03 (Asia/Calcutta)  
**Host:** `https://leadorbit-tsaf.onrender.com`  
**Meta App:** LeadOrbitGamingApp (`1828424055013488`)  
**Login config:** LeadOrbitUserAds (`29725140923748718`)

## Executive verdict

| Item | Status |
|------|--------|
| LeadOrbit OAuth code path (state, token exchange, asset ownership, encryption) | **PASS** (lab + code audit) |
| Compliance callbacks (deauthorize + data deletion) | **PASS** (deployed + probed) |
| Privacy policy URL | **PASS** |
| Unauthenticated Meta Connect rejection | **PASS** (code + tests; needs redeploy) |
| Customer Facebook `/me` id + name storage | **PASS** (code + migration; needs redeploy) |
| OAuth URL `config_id` + `override_default_response_type=true` | **PASS** (code + tests; needs redeploy) |
| Real customer Facebook Login dialog | **BLOCKED** — Meta Dashboard |
| End-to-end customer authorize → asset pick → save | **BLOCKED** until Login dialog works |

**Do not claim customer Meta authorization works until a non–app-role Facebook user completes Connect Meta successfully.**

---

## 1. “Feature unavailable” root cause

Screenshot / dialog text:

> Facebook Login is currently unavailable for this app as we are updating additional details for this app.

This appears on **Meta’s** `facebook.com/.../dialog/oauth` page **before** any redirect to LeadOrbit. It is **not** caused by:

- Missing deauthorize / data-deletion callbacks (those are live)
- Missing privacy policy (live at `/privacy`)
- Customer Facebook User ID handling (resolved only *after* authorization)
- LeadOrbit JWT / state bugs (dialog never reaches our callback)

### Exact Meta Dashboard actions (manual)

1. Open [developers.facebook.com/apps](https://developers.facebook.com/apps) → **LeadOrbitGamingApp**.
2. Complete any pending **Data Use Checkup** (app often shown in red until done).
3. **App Review → Permissions and Features** (or Use cases → permissions):
   - Set **`public_profile`** to **Advanced Access** (“Increase access” / “Get Advanced Access”).
   - Do the same for **`email`** if the Login configuration requests it.
4. Confirm app is **Live** / Published (not Development-only for external users).
5. Complete **Business Verification** if Meta requires it for new Advanced Access requests.
6. Confirm Facebook Login for Business configuration **LeadOrbitUserAds** (`29725140923748718`):
   - Token type compatible with **user** access (name suggests User token).
   - Permissions include the Marketing / Pages / leads set LeadOrbit uses (see below).
7. **Valid OAuth Redirect URIs** must include exactly:  
   `https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback`
8. Callbacks:  
   - Deauthorize: `https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/deauthorize`  
   - Data deletion: `https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/data-deletion`  
   - Privacy: `https://leadorbit-tsaf.onrender.com/privacy`

**Quick tell:** If an Admin/Developer/Tester on the app can complete Login but a normal customer cannot → Advanced Access / Live mode is still the blocker.

---

## 2. Generated OAuth URL (after this fix)

Shape (parameters URL-encoded):

```
https://www.facebook.com/v21.0/dialog/oauth
  ?client_id=1828424055013488
  &redirect_uri=https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback
  &state={orgId}.{nonce}
  &response_type=code
  &override_default_response_type=true
  &config_id=29725140923748718
```

- Uses **`config_id`** (Facebook Login for Business) — **no `scope=`** in the URL.
- Permissions come from the Login configuration in the Dashboard, not from hard-coded scopes in the redirect.
- Documented permission set in code (`MetaOAuthService.REQUIRED_PERMISSIONS`):  
  `ads_management`, `ads_read`, `pages_show_list`, `pages_read_engagement`, `pages_manage_ads`, `business_management`, `leads_retrieval`  
  (plus `public_profile` / optionally `email` from Login for Business defaults).

---

## 3. Customer authorization journey

1. Customer registers / signs in to LeadOrbit (JWT).
2. Opens **Integrations → Meta Ads** (`/app/{orgId}/meta`).
3. Clicks **Connect Meta Account** → `POST /api/v1/orgs/{orgId}/meta/oauth/start` (JWT + owner/admin).
4. Backend creates pending OAuth (`nonce` bound to org + user, 15m TTL, one-time).
5. Browser opens Meta dialog with `state=orgId.nonce` + `config_id`.
6. Customer authorizes → Meta redirects to backend callback with `code` + `state`.
7. Backend: validate pending → exchange code → long-lived token → attach to pending → redirect to frontend `?step=pick&nonce=…`.
8. Customer selects Business / Ad Account / Page / Pixel / Instant Form.
9. `POST .../oauth/complete`: ownership checks + Graph `/me?fields=id,name` → store encrypted token + **customer** `meta_user_id` / `meta_user_name` on the org.
10. Campaigns created via LeadOrbit are **PAUSED** until explicitly launched; spend bills the **customer Ad Account**.

---

## 4. Security checklist

| Control | Status |
|---------|--------|
| JWT required for OAuth start / complete / disconnect / refresh | **PASS** (`requireAuthenticatedRole`; rejects `legacy-local`) |
| Cryptographic nonce + state `orgId.nonce` | **PASS** |
| Pending bound to initiating user + org; expiry; single-use | **PASS** |
| Redirect URI from env / exact https | **PASS** (must match Dashboard) |
| Long-lived exchange required (no silent short-lived) | **PASS** |
| Tokens encrypted at rest (`TOKEN_ENCRYPTION_KEY`) | **PASS** when key set |
| Asset ownership validation | **PASS** |
| Cross-org replace requires `replaceExisting` | **PASS** |
| App ID never used as customer Meta user id | **PASS** |
| No tokens/secrets in audit detail for compliance | **PASS** |

---

## 5. Compliance callback URLs

| Dashboard field | URL |
|-----------------|-----|
| Deauthorize Callback URL | `https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/deauthorize` |
| Data Deletion Request URL | `https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/data-deletion` |

Status page (returned in deletion JSON `url`):  
`https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/data-deletion/status/{confirmation_code}`

Live probes: GET → 405 (POST-only); POST bad `signed_request` → 400 `invalid_signed_request`.

---

## 6. Render environment variables

Confirm in Render (do not paste secrets):

| Variable | Expected |
|----------|----------|
| `META_ADS_APP_ID` | `1828424055013488` |
| `META_ADS_APP_SECRET` | set (secret) |
| `META_ADS_LOGIN_CONFIG_ID` | `29725140923748718` |
| `META_ADS_OAUTH_REDIRECT_URI` | `https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback` |
| `META_WEBHOOK_VERIFY_TOKEN` | set |
| `META_ADS_DEMO_MODE` | `false` |
| `META_ADS_ALLOW_ENV_FALLBACK` | `false` |
| `TOKEN_ENCRYPTION_KEY` | ≥32 chars, ≠ JWT secret |
| `APP_URL` | `https://leadorbit-tsaf.onrender.com` |
| `FRONTEND_URL` | same host if combined Docker, or Next frontend URL |
| `API_AUTH_REQUIRED` | prefer `true` after cutover (Meta Connect already rejects anonymous) |

Blueprint (`render.yaml`) now declares demo/fallback false + `TOKEN_ENCRYPTION_KEY` sync.

---

## 7. Code changes in this pass

- Reject unauthenticated Meta Connect when `API_AUTH_REQUIRED=false`.
- OAuth URL adds `override_default_response_type=true`; returns `configId`.
- Graph `/me?fields=id,name`; store `meta_user_id` + `meta_user_name`; reject App ID as user id.
- Frontend shows Facebook account on connected status.
- Tests: `MetaOAuthAuthRequiredTest`, `MetaOAuthStartUrlTest`.
- Migration `lo_meta_user_name` applied on Supabase.

---

## 8. What still blocks production customer auth

1. Meta **Advanced Access** for `public_profile` (and related Dashboard checkup / Live / Business Verification).
2. Redeploy this branch to Render so auth + `/me` name + OAuth URL fixes are live.
3. Manual E2E: non–app-role Facebook user → Connect → authorize → pick assets → Save → encrypted row + `meta_user_id`.
