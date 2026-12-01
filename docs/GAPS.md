# Incomplete features & known risks

## Incomplete vs full SaaS brief (2026-12-02)

1. **Meta Insights analytics** — spend/impressions/CPL not synced; Analyst labels gaps honestly.
2. **Instant Forms webhook** — website landing capture works; Meta leadgen webhook incomplete.
3. **Supabase Storage media** — property/creative uploads not fully wired; image gen returns provider URL when available.
4. **Campaign pause/resume UI** — create PAUSED on approve; lifecycle mutations incomplete.
5. **Email delivery** — verify/reset tokens issued; no SendGrid/SES yet (dev returns URL).
6. **Payment webhooks** — checkout sets `pending_payment` only; Razorpay/Stripe not connected.
7. **WhatsApp / phone omnichannel** — not integrated.
8. **Invites & Manager RBAC** — roles exist; invite acceptance + manager matrix incomplete.
9. **Token encryption at rest** — Meta tokens still plaintext CLOB/TEXT.
10. **Thymeleaf cutover** — legacy HTML still reachable when auth not forced.
11. **Notifications / durable jobs** — table exists; workers incomplete.
12. **Video generation** — scripts via copilot possible; real video provider not integrated.

## Mitigations in current release

- JWT + org membership on SaaS REST APIs
- Rate limit on public lead POST
- Audit log + AI usage recording
- Honest AI/billing failure modes (no fake payments or fake images)
- Dual Render docs + CORS/JWT guidance
- Tenant isolation automated test
