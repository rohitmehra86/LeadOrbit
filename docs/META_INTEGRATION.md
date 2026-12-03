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
| `TOKEN_ENCRYPTION_KEY` | Required (≥32 char random; not JWT secret) |
| `META_WEBHOOK_VERIFY_TOKEN` | Hub challenge token |
| `META_GRAPH_API_VERSION` | Optional (default `v21.0`) |

Startup fails on `supabase` / `prod` profiles if production Meta config is invalid.

## Meta Developer App checklist

1. Create a **Business** type app at developers.facebook.com.
2. Add **Marketing API** + **Facebook Login for Business**.
3. Create a Login for Business configuration; copy config ID → `META_ADS_LOGIN_CONFIG_ID`.
4. Valid OAuth redirect URI = backend callback URL above.
5. Privacy Policy URL (App settings): `https://leadorbit-tsaf.onrender.com/privacy`
   (alias: `/privacy-policy`). Must be a public `https` page that loads without login.
6. Request App Review for permissions actually used (see below).
7. Complete Business Verification when required for live ads access.
8. Subscribe webhooks (leadgen) with `META_WEBHOOK_VERIFY_TOKEN`.

## Permissions (`MetaOAuthService.REQUIRED_PERMISSIONS`)

Listed in Java for documentation; **Login config + App Review** must actually grant them:

- `ads_management`, `ads_read`
- `pages_show_list`, `pages_read_engagement`, `pages_manage_ads`
- `business_management`
- `leads_retrieval`

Do not assume listing permissions in code grants them.

## Customer journey

1. Register / sign in to LeadOrbit (Meta is **optional**).
2. Open **Meta Connect**.
3. Click **Connect Meta Account** → official Meta OAuth.
4. Authorize LeadOrbit’s platform app.
5. Select Business (optional filter), Ad Account, Page, Instagram, Pixel, Instant Form.
6. Save (server validates asset ownership). Switching accounts requires explicit replace confirmation.

## Security notes

- OAuth `state` = `orgId.nonce` with cryptographically random nonce.
- Pending rows expire (15m), bind org + initiating user, one-time consume.
- Long-lived token exchange **must** succeed; short-lived is not silently accepted as long-lived.
- Tokens encrypted at rest (`enc:v1:` AES-GCM) with `TOKEN_ENCRYPTION_KEY`.
- Graph calls prefer `Authorization: Bearer` headers; pagination + limited retries on rate limits.

## Demo mode

`META_ADS_DEMO_MODE=true` only for isolated local/dev when App ID/Secret are unset. Forbidden in production profiles.
