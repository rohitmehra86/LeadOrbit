# Meta Page leadgen subscription

LeadOrbit extends the existing Meta OAuth + webhook stack so each customer Facebook Page is subscribed to Instant Form (`leadgen`) webhooks for the LeadOrbit Meta App.

## Required permissions

Documented in `MetaOAuthService.REQUIRED_PERMISSIONS` / `LEADGEN_SUBSCRIPTION_PERMISSIONS`. Listing them in code does **not** grant them — Login for Business config + App Review must include:

| Permission | Why |
|------------|-----|
| `pages_show_list` | List customer Pages during connect |
| `pages_manage_metadata` | `POST /{page-id}/subscribed_apps` |
| `leads_retrieval` | Fetch lead field data after webhook |

Also keep existing ads permissions for campaign tooling. At runtime LeadOrbit calls `debug_token` and refuses subscription with **reauthorization required** when scopes are missing.

## OAuth reauthorization

If Meta Connect predates these permissions, or the user declined them:

1. Open **Meta Connect** → status shows **Reauthorization required**.
2. Click **Reconnect Meta (reauthorize)** and approve Page permissions.
3. Re-select the Page and save, or use **Retry after reconnect**.

## Lifecycle

1. Customer completes Meta OAuth and selects a Facebook Page.
2. LeadOrbit resolves the **Page access token**, encrypts it at rest (`enc:v2:` AES-GCM + AAD bound to org + page + `kind=page_access_token`), and stores it separately from the user OAuth token (`enc:v1:`).
3. `POST /{page-id}/subscribed_apps` with `subscribed_fields=leadgen` using the Page token.
4. `GET /{page-id}/subscribed_apps` confirms LeadOrbit’s app is subscribed to `leadgen`.
5. Status is persisted (`subscribed` / `failed` / `reauth_required` / …). Success is never claimed without Meta confirmation.
6. UI shows connection + leadgen status; **Lead integration ready** is true only when status is `subscribed`.
7. Webhooks at `POST /api/v1/meta/webhooks/leads` are durably accepted (`RECEIVED`), processed (`PROCESSING`), then `SUCCEEDED` / `RETRY_PENDING` / `FAILED`.

## Safe APIs (no tokens)

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/api/v1/orgs/{orgId}/meta/status` | Connection + nested `leadgenSubscription` + `leadIntegrationReady` |
| GET | `/api/v1/orgs/{orgId}/meta/leadgen-subscription` | Subscription status only |
| POST | `/api/v1/orgs/{orgId}/meta/leadgen-subscription/retry` | Idempotent subscribe + verify |
| POST | `/api/v1/orgs/{orgId}/meta/leadgen-subscription/verify` | Re-check Meta `subscribed_apps` |

Raw Page / user tokens are never returned to the frontend and are never logged.

## Webhook reliability

- Unique `leadgen_id` dedupe on `lo_meta_webhook_events`.
- Accept first, process async / best-effort; scheduled worker recovers `RETRY_PENDING` and abandoned `PROCESSING`.
- CRM lead insert is idempotent via `lo_leads.meta_leadgen_id` (per org).
- Org ownership resolved from verified Page / Instant Form on `lo_meta_connections`.

## Troubleshooting

| Symptom | Check |
|---------|--------|
| Reauthorization required | Missing scopes; reconnect with Login config that includes `pages_manage_metadata` |
| Subscription failed | Page role, expired Page token, App not live / not allowed for that Page |
| Lead integration ready = No | Subscription not verified; Retry Subscription |
| Webhook 401 | `META_ADS_APP_SECRET` mismatch / missing `X-Hub-Signature-256` |
| Hub challenge fail | `META_WEBHOOK_VERIFY_TOKEN` |
| Leads not appearing | Page not subscribed; wrong Page id; worker backlog; Graph lead fetch error in event `last_error` |

## Live verification

Do **not** claim live Meta subscription success until `GET /{page-id}/subscribed_apps` against the real Graph API shows LeadOrbit’s app with `leadgen`. Automated tests mock Graph; staging smoke must use a real Page after App Review.

## Env

See `.env.example`: `META_ADS_*`, `TOKEN_ENCRYPTION_KEY`, `META_WEBHOOK_VERIFY_TOKEN`, optional `META_LEADGEN_POLL_MS` / `META_LEADGEN_ABANDONED_SECONDS`.
