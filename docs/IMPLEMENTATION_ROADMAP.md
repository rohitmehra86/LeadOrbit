# LeadOrbit Implementation Roadmap

Aligned to the master prompt phases. **Ship order = dependency order.**

## Phase 1 — Audit & foundations ✅ (this cut)
- [x] Repository audit
- [x] `IMPLEMENTATION_AUDIT.md`
- [x] `IMPLEMENTATION_ROADMAP.md`
- [x] Refresh `PRODUCT_READINESS.md`
- [ ] Regression baseline recorded in CI notes

## Phase 2 — AI provider platform (in progress)
- [x] DB: `lo_ai_credentials`, model registry seed table
- [x] Encrypt credentials via existing `TokenCrypto`
- [x] API: list/add/test/delete org AI credentials
- [x] Settings → AI Providers UI (org + personal scope)
- [x] Resolve credential: personal → org → platform env fallback (explicit)
- [x] OpenRouter chat path + OpenAI path in creative generate; Anthropic/Gemini probe on test
- [ ] Full OpenRouter/Anthropic/Gemini generation adapters for all modalities
- [ ] Full capability registry sync from providers
- [ ] Usage dashboard UI + hard limits
- [ ] Managed LeadOrbit AI (blocked on billing entitlements)

## Phase 3 — Campaign Wizard + maps (in progress)
- [x] Six-step shell: Property → Objective → Audience → Budget → Creatives → Review
- [x] Property picker (existing properties) + inline create fields
- [x] Audience region model (multi radius + polygon GeoJSON)
- [x] Map UI scaffold + Places geocode when Maps key set; editable fallback panel otherwise
- [x] Meta targeting adapter (radius → Meta custom locations; polygon requires approval)
- [x] Housing Special Ad Category flag on adapter output
- [x] Draft API persistence (`lo_campaign_drafts`) + sessionStorage
- [ ] Terra Draw Google adapter (map-native vertex edit)
- [ ] Turf.js exact multipolygon union coverage

## Phase 4 — AI Creative Studio
- [ ] Strategy + multi-field copy workspace
- [ ] Image gen/edit jobs + Supabase Storage versions
- [ ] Placement previews (simulated vs Meta preview API)
- [ ] Save creative to campaign

## Phase 5 — Meta depth
- [ ] Advantage+ Creative opt-ins (`text_generation`, `image_uncrop`, …)
- [ ] Preview-before-activate UX
- [ ] Insights dashboard wiring
- [ ] Lead Ads webhook hardening

## Phase 6 — CRM intelligence
- [ ] Dedup rules
- [ ] Explainable AI lead score
- [ ] Follow-up drafts + assignment hints

## Phase 7 — Analytics & optimization
- [ ] Unified marketing analytics from Meta + CRM
- [ ] Approval-based AI recommendations only

## Phase 8 — Hardening
- [ ] E2E Playwright (wizard + map + publish paused)
- [ ] Security review BYOK + tenant isolation
- [ ] Production readiness sign-off

## This delivery slice (commit target)

1. Docs (Phase 1).  
2. AI credentials BYOK foundation (Phase 2 MVP).  
3. Six-step wizard + audience regions + Maps loader (Phase 3 MVP).  
4. Tests for new backend pieces; typecheck/build.  
5. Honest PRODUCT_READINESS update.
