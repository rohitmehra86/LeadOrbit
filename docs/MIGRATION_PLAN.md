# LeadOrbit migration plan

## Completed

1. **Phase 1 — Audit** → `docs/ARCHITECTURE_AUDIT.md`
2. **Phase 2 — Monorepo + Next.js** → `frontend/`, `backend/`, `database/`, `docs/`
3. **Phase 3 — Auth / onboarding** → JWT register/login, org create, memberships
4. **Phase 4 — Screen migration** → Next App Router routes for all required screens; Thymeleaf retained
5. **Phase 5 — Properties + Creative Studio** → property CRUD API/UI; creative generate (OpenAI or templates)
6. **Phase 6 — Meta + leads** → existing Meta OAuth/launch preserved; secured/legacy flag; public lead rate limit
7. **Phase 7 — CRM + analytics** → stages, activities, pipeline; reports use real counts only (no fake spend)
8. **Phase 8 — Deploy/security/tests** → dual `render.yaml`, tenant isolation test, docs

## Remaining (documented, not fake-filled)

- Deploy Next.js as Render `leadorbit-frontend` and point `NEXT_PUBLIC_API_BASE_URL` / CORS / `FRONTEND_URL`
- Set `API_AUTH_REQUIRED=true` after Next cutover
- Meta Insights spend/CPL sync
- Instant Form webhook ingest
- Meta token encryption at rest
- Remove or lock Thymeleaf HTML routes
- Supabase Storage for property/creative images in Next UI
