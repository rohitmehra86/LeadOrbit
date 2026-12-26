# Incomplete features & known risks

## Production-critical status

| Area | Status |
|------|--------|
| Platform Meta App + customer OAuth | Hardened (pending live App Review / staging verify) |
| Meta token encryption at rest | Implemented; require `TOKEN_ENCRYPTION_KEY` in prod |
| OAuth CSRF / expiry / one-time consume | Implemented + automated tests |
| Server-side asset authorization | Implemented for ad account/page/pixel/form/IG |
| Customer-owned Ad Account launches | Implemented (no global LeadOrbit act_*) |
| Demo mode isolation | Local only; blocked on supabase/prod profiles |
| Resend / Razorpay / Stripe | Integrated; need live credentials |
| Full E2E sandbox Meta journey | **Not executed in this environment** |

## Still incomplete

1. WhatsApp / telephony omnichannel
2. Durable notification workers
3. Multiple simultaneous Meta connections per org (currently one primary + explicit replace/switch)
4. Force `API_AUTH_REQUIRED=true` + retire Thymeleaf in production
5. Live Meta App Review evidence pack
6. Apply `20261226120000_lo_auth_gaps.sql` on staging before production
7. Enable the Supabase Google provider only if Google sign-in should be offered
8. Live verification of password change, recovery codes, and org MFA policy after the new migration is applied
