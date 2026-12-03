# LeadOrbit — Architecture Audit (baseline)

**Date:** 2026-12-01 · **Branch:** `main` · **Baseline tests:** 7/7 pass (`mvn test`)

## Current architecture (verified)

- **Stack:** Spring Boot 3.4.5 / Java 21 / Thymeleaf / JDBC (H2 local, Supabase Postgres prod)
- **Host:** Render Docker (`leadorbit-tsaf.onrender.com`)
- **Scope:** Meta Connect → PAUSED website-lead campaigns → public landing → lead capture
- **Auth:** None (orgId path param only)

## Screens (Thymeleaf)

| Screen | Route |
|--------|-------|
| Dashboard | `/`, `/app/orgs/{orgId}` |
| Connect Meta | `/app/orgs/{orgId}/settings/meta-connect` |
| Launch / Creative Studio | `/app/orgs/{orgId}/marketing` |
| Campaigns | `/app/orgs/{orgId}/campaigns` |
| Leads | `/app/orgs/{orgId}/leads` |
| Public landing | `/p/{orgId}/{slug}` |
| Privacy | `/privacy` |
| Terms | `/terms` |

## Critical security gaps (blocking production SaaS)

1. No authentication / Spring Security
2. No org membership / RBAC — any caller with an org UUID can act
3. Lead PII list/CSV unauthenticated
4. Meta launch/approve unauthenticated
5. OAuth pending tokens usable via nonce
6. H2 console enabled on `local` profile
7. No rate limit on public lead ingest

## Incomplete vs SaaS target

Missing: login/register, multi-tenant users/roles, properties, CRM stages/assignment, AI OpenAI integration, analytics from Meta insights, team management, dual Render frontend+backend deploy.

## Target

Monorepo: `frontend/` (Next.js) + `backend/` (Spring Boot API) + `database/` + `docs/`. Preserve Meta business logic; add JWT auth + tenant isolation; migrate UI to Next.js.

## Phase status (post-migration slice)

- Monorepo layout + Next.js App Router screens for all required SaaS routes
- JWT auth, org membership, CRM stages, properties, creative generate API
- Org-scoped REST secured; public lead rate limit; audit log
- Residual gaps: see `docs/GAPS.md` and `docs/SECURITY.md` (Thymeleaf still public)
