# Incomplete features & known risks

## Production-critical status (2026-12-02)

| Area | Status |
|------|--------|
| Meta token encryption at rest | Implemented (AES-GCM); set `TOKEN_ENCRYPTION_KEY` in prod |
| RBAC owner/admin/manager/agent | Implemented on key APIs; expand as new endpoints land |
| Session revoke | Implemented (`lo_sessions` + logout) |
| Resend email | Integrated; delivery requires `RESEND_API_KEY` |
| Razorpay/Stripe checkout + signed webhooks | Implemented; activate only after webhook; keys required |
| Quota enforcement | Server-side for users/leads/campaigns/AI |
| Meta Instant Form webhook | Verify + HMAC ingest + idempotency; needs Meta app webhook config |
| Meta Insights | API wired; needs live connected ad account |
| Supabase Storage | Upload path wired; needs service role + bucket |
| Full E2E sandbox journey | Not executed in this environment |

## Still incomplete

1. WhatsApp / telephony omnichannel
2. Durable notification workers
3. Private signed download URLs for non-public buckets
4. Force `API_AUTH_REQUIRED=true` + retire Thymeleaf in production
5. Live payment webhook reconciliation runbooks with sandbox receipts
