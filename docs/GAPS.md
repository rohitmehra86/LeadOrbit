# Incomplete features & known risks

## Incomplete vs full SaaS brief

1. **Meta Insights analytics** — spend, impressions, CPL not synced; Reports shows only DB-backed counts.
2. **Instant Forms lead webhook** — website landing capture works; Meta leadgen webhook ingestion not wired.
3. **AI image generation** — copy generation via OpenAI/templates; image gen/upload to Supabase Storage not shipped in Next UI (backend Meta image URL/hash path still works from launch payload).
4. **Campaign pause/resume via Next** — create PAUSED on approve; status mutation UI/API incomplete.
5. **Property ↔ campaign hard FK UI** — properties exist; associating every launch to `property_id` optional/not enforced.
6. **Thymeleaf cutover** — legacy HTML still publicly reachable; must lock or remove before declaring production-ready.
7. **Token encryption at rest** — Meta tokens stored as DB CLOB/TEXT.
8. **Invite-by-email without prior account** — team add requires existing registered user.
9. **Supabase Storage / RLS app usage** — migrations enable RLS flags; Java uses service JDBC, not end-user Supabase Auth.

## Mitigations in this release

- JWT + org membership on REST APIs
- Rate limit on public lead POST
- Audit log table + writes on critical actions
- Dual Render blueprint + CORS/JWT/FRONTEND_URL docs
- Tenant isolation automated test
