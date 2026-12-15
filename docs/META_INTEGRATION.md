# Meta integration setup (customer-owned Ad Accounts)

## Architecture

- **LeadOrbit** owns **one** Meta Developer App (`META_ADS_APP_ID` / `META_ADS_APP_SECRET` / `META_ADS_LOGIN_CONFIG_ID`).
- **Customers** own their Meta Business Portfolio, Ad Account, Pages, Instagram, Pixel, Instant Forms, and **payment method**.
- Meta bills the **customer Ad Account** directly. LeadOrbit never collects advertising payment credentials.
- Customers never create a Meta Developer App or paste App ID/Secret into LeadOrbit.

## Render environment

| Variable | Production |
|----------|------------|
| `META_ADS_APP_ID` | Required |
| `META_ADS_APP_SECRET` | Required |
| `META_ADS_LOGIN_CONFIG_ID` | Required (Facebook Login for Business config) |
| `META_ADS_OAUTH_REDIRECT_URI` | `https://<host>/api/v1/meta/oauth/callback` |
| `META_ADS_DEMO_MODE` | **`false`** |
| `META_ADS_ALLOW_ENV_FALLBACK` | **`false`** |
| `TOKEN_ENCRYPTION_KEY` | Required (≥32 char random; not JWT secret). **Must stay stable** — rotating it makes stored Meta tokens unreadable until customers reconnect. Status UI surfaces `tokenUnreadable` instead of crashing. |
| `META_WEBHOOK_VERIFY_TOKEN` | Hub challenge token |
| `META_GRAPH_API_VERSION` | Optional (default `v21.0`) |

Startup fails on `supabase` / `prod` profiles if production Meta config is invalid.

## Exact Meta Developer Dashboard URLs (production host)

Use your public Render host (example: `https://leadorbit-tsaf.onrender.com`):

| Meta setting | Exact URL |
|--------------|-----------|
| Valid OAuth Redirect URI | `https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback` |
| Deauthorize Callback URL | `https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/deauthorize` |
| Data Deletion Request URL (POST callback) | `https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/data-deletion` |
| Data deletion instructions URL (GET / Basic settings) | `https://leadorbit-tsaf.onrender.com/data-deletion` |
| Privacy Policy URL | `https://leadorbit-tsaf.onrender.com/privacy` |
| Terms of Service URL | `https://leadorbit-tsaf.onrender.com/terms` |
| Data deletion status (returned by API) | `https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/data-deletion/status/{confirmation_code}` |

**Basic → User data deletion:** prefer the dropdown **Data deletion instructions URL** →
`https://leadorbit-tsaf.onrender.com/data-deletion` (public GET page). The API path also serves GET
HTML instructions; Meta’s automated deletion still POSTs `signed_request` to the same API path.

Do **not** change the OAuth callback path — customers return to Next `/app/{orgId}/meta?step=pick&nonce=...`.

**Pick-step auth:** After Meta redirects back, the pick page may load before JWT hydrate. Staging runs with `API_AUTH_REQUIRED=true`, so `GET /api/v1/orgs/{orgId}/meta/oauth/assets` is permitAll for that nonce-bound asset list (controller validates the pending nonce). Saving still requires a LeadOrbit JWT (`POST …/oauth/complete`). The UI waits for auth hydrate and retries assets with the Bearer token when present.

**Pick-step save / reconnect:**

- `POST …/oauth/complete` accepts `replaceExisting` as boolean or string (`true` / `1` / `yes`). When the existing row is `tokenUnreadable`, complete auto-replaces even if the client sends `false`.
- Graph field expansions with `{…}` (Instagram / business) are URL-encoded before `URI.create` — raw braces caused staging `Illegal character in query`.
- Instagram lookup soft-fails on the assets endpoint so Pixel / Instant Form selection still works.
- After a successful save, the UI hard-navigates to `/app/{orgId}/meta?connected=1` (no `step=pick`), which exits the OAuth shell and restores the main AppShell Integrations view.

## Meta Developer App checklist

1. Create a **Business** type app at developers.facebook.com.
2. Add **Marketing API** + **Facebook Login for Business**.
3. Create a Login for Business configuration; copy config ID → `META_ADS_LOGIN_CONFIG_ID`.
4. Set the OAuth redirect + deauthorize + data deletion URLs from the table above.
5. Privacy Policy URL: `https://leadorbit-tsaf.onrender.com/privacy` (must load without login).
6. Terms of Service URL: `https://leadorbit-tsaf.onrender.com/terms` (alias: `/terms-of-service`; must load without login).
7. App Review → Permissions and Features: request **Advanced Access** for `public_profile` (required for Facebook Login for Business for users without an app role).
8. Complete any pending **Data Use Checkup** and **Business Verification** when prompted.
9. Subscribe webhooks (leadgen) with `META_WEBHOOK_VERIFY_TOKEN`.

## Error: “Facebook Login is currently unavailable for this app as we are updating additional details for this app”

**Root cause is Meta App Dashboard configuration — not LeadOrbit OAuth code.**

Typical causes (in order):

1. Pending **Data Use Checkup** on the app (finish the red checkup in developers.facebook.com).
2. Missing **Advanced Access** for `public_profile` (and often `email`) under App Review → Permissions and Features. Standard Access only works for people with an app role.
3. App switched to **Live** without Advanced Access / Business Verification.
4. Privacy Policy / app details recently saved and Meta still propagating (retry after they show as saved).

LeadOrbit’s OAuth callback (`/api/v1/meta/oauth/callback`) is unchanged. Fix the Meta app checklist above, then retry Connect Meta with a Facebook user that is **not** on the app team to confirm Advanced Access.

## Permissions (`MetaOAuthService.REQUIRED_PERMISSIONS`)

Listed in Java for documentation; **Login config + App Review** must actually grant them:

- `ads_management`, `ads_read`
- `pages_show_list`, `pages_read_engagement`, `pages_manage_ads`, `pages_manage_metadata`
- `business_management`
- `leads_retrieval`
- `instagram_basic` — reads the Page's linked Instagram account so ads also run on Instagram. Also tick the **Instagram accounts** asset in the Login config. Without it the Connect screen shows "Meta login is missing the instagram_basic permission".

Leadgen Page subscription also requires runtime-granted `pages_manage_metadata`, `pages_show_list`, and `leads_retrieval`. See [`META_LEADGEN_SUBSCRIPTION.md`](./META_LEADGEN_SUBSCRIPTION.md).

Do not assume listing permissions in code grants them.

## Customer journey (any signed-in org member)

1. Register / sign in to LeadOrbit (creates your organization; Meta is optional until publish).
2. Open **Integrations → Meta**.
3. Click **Connect Meta Account** → log in with **your** Facebook / Meta Business credentials.
4. Authorize LeadOrbit’s platform app (one Meta Developer App for the product; customers never paste App ID/Secret).
5. Select Business (optional filter), Ad Account, Page, Instagram, Pixel, Instant Form.
6. Save (server validates asset ownership). Switching accounts requires explicit replace confirmation.
7. Campaign Wizard → **Approve and create (paused)** publishes to **your** Ad Account. Meta bills you directly.
8. Activation (ACTIVE / spend) stays limited to owner / admin / manager.

## Security notes

- OAuth `state` = `orgId.nonce` with cryptographically random nonce.
- Pending rows expire (15m), bind org + initiating user, one-time consume.
- Long-lived token exchange **must** succeed; short-lived is not silently accepted as long-lived.
- Tokens encrypted at rest (`enc:v1:` AES-GCM) with `TOKEN_ENCRYPTION_KEY`.
- Graph calls prefer `Authorization: Bearer` headers; pagination + limited retries on rate limits.

## Demo mode

`META_ADS_DEMO_MODE=true` only for isolated local/dev when App ID/Secret are unset. Forbidden in production profiles.
