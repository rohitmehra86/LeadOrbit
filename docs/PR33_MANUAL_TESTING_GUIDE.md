# LeadOrbit PR #33 — Live Production Manual Testing Guide

- **Live Production URL**: `https://leadorbit-tsaf.onrender.com`
- **Pull Request**: [#33 — Auth, Multi-Tenant Orgs, Invitations, RBAC & Teams](https://github.com/rohitmehra86/LeadOrbit/pull/33)
- **Target Audience**: Post-release manual QA by Rohit / LeadOrbit engineering

---

## Safety Rules Before You Start (READ FIRST)

1. **Use dedicated synthetic test accounts and synthetic test organizations ONLY.**
   - Recommended test identities (use Gmail `+` aliases on an inbox you control):
     - **Test Owner (Account A)**: `qa.owner+<YYYYMMDD>@yourdomain.com`
     - **Test Member / Admin (Account B)**: `qa.member+<YYYYMMDD>@yourdomain.com`
     - **Test Secondary Tenant Owner (Account C)**: `qa.otherorg+<YYYYMMDD>@yourdomain.com`
   - Recommended test organizations:
     - **Primary QA Org**: `QA Sandbox Alpha` (slug `qa-sandbox-alpha-<YYYYMMDD>`)
     - **Secondary QA Org (Tenant Isolation)**: `QA Sandbox Beta` (slug `qa-sandbox-beta-<YYYYMMDD>`)
     - **Disposable Org (Soft-Delete Test)**: `QA Disposable Delete Me`
2. **NEVER run destructive tests on real customer organizations or your live Meta production account.**
   - Specifically: **never** soft-delete a real org, **never** click **Disconnect** on a live customer Meta connection, **never** publish paid ad spend to live Meta Ad Accounts unless using a paused/draft campaign, and **never** alter real customer billing/subscriptions.
3. **Cold-start note**: `leadorbit-tsaf.onrender.com` may take 30–50 seconds to wake on the very first request after idle. Confirm `https://leadorbit-tsaf.onrender.com/api/v1/health` returns `{"status":"ok","db":"up"}` before timing flows.
4. **Tests marked `[EXTERNAL CONFIG REQUIRED]` or `[NON-DESTRUCTIVE CHECK ONLY ON LIVE PROD]`**: Follow the safety note in each module; do not force live ad spend or destructive customer changes.

---

## Master Sign-Off Summary

- [ ] Module 1: Registration and login (`TC-01`)
- [ ] Module 2: Email verification and password reset (`TC-02`)
- [ ] Module 3: MFA and recovery codes (`TC-03`)
- [ ] Module 4: Organization creation and switching (`TC-04`)
- [ ] Module 5: Organization profile (`TC-05`)
- [ ] Module 6: Invitations and acceptance (`TC-06`)
- [ ] Module 7: Ownership transfer and last-Owner protection (`TC-07`)
- [ ] Module 8: All 7 RBAC roles and permissions (`TC-08`)
- [ ] Module 9: Team creation and management (`TC-09`)
- [ ] Module 10: Cross-tenant isolation (`TC-10`)
- [ ] Module 11: Organization soft deletion (`TC-11`)
- [ ] Module 12: Meta and Facebook integration (`TC-12`)
- [ ] Module 13: Instagram integration (`TC-13`)
- [ ] Module 14: WhatsApp integration (`TC-14`)
- [ ] Module 15: Campaign management (`TC-15`)
- [ ] Module 16: Lead ingestion and CRM (`TC-16`)
- [ ] Module 17: Creative Studio (`TC-17`)
- [ ] Module 18: Analytics (`TC-18`)
- [ ] Module 19: Billing and subscription behavior (`TC-19`)

---

## Module 1 — Registration and Login

### `TC-01`: New User Registration, Login, Logout & Invalid-Credential Handling
- **Feature**: Supabase Auth email/password signup, sign-in, session persistence, and sign-out.
- **Exact URLs**:
  - Signup: `https://leadorbit-tsaf.onrender.com/signup` (alias `/register`)
  - Login: `https://leadorbit-tsaf.onrender.com/login`
- **Navigation Steps**:
  1. Open `/signup` in a clean incognito browser window.
  2. Enter Account A synthetic details and submit.
  3. Complete email verification (see `TC-02`) if Supabase email confirmation is enabled, then open `/login`.
  4. Attempt login once with a deliberately wrong password, then log in with the valid password.
  5. Reload the dashboard (`Cmd/Ctrl + R`), then click **Sign out** from the top/sidebar user menu and try revisiting `/app/<orgId>/dashboard`.
- **Buttons to Click**: **Create account** / **Sign up** -> **Sign in** -> **Sign out**.
- **Synthetic Test Data**:
  - Full name: `QA Owner Alpha`
  - Email: `qa.owner+<YYYYMMDD>@yourdomain.com`
  - Password (strong): `LeadOrbitQA!2026#A`
  - Wrong password check: `WrongPass!999`
- **Expected Result**:
  - Wrong password shows a generic invalid-credentials error without revealing whether the account exists.
  - Valid login lands on `/onboarding` (if no org) or `/app/<orgId>/dashboard`.
  - Reload preserves session; **Sign out** revokes the session and redirects `/app/<orgId>/dashboard` back to `/login`.
  - Browser Network tab confirms `POST /api/v1/auth/register` / `POST /api/v1/auth/password/forgot` NEVER return `verifyUrl` or `resetUrl` in production (`LEADORBIT_EXPOSE_DEV_AUTH_LINKS=false`).
- **Failure Indicators**:
  - 500 error on `/api/v1/auth/me` or `/api/v1/auth/session`.
  - Plaintext `verifyUrl` or `resetUrl` leaked in JSON response.
  - Stayed logged in after clicking **Sign out** and refreshing.
- **Troubleshooting**:
  - Check `GET https://leadorbit-tsaf.onrender.com/api/v1/auth/providers` returns `supabase: true`.
  - In Supabase Dashboard (`kqmuxocbmtydkxdvmypy`) -> **Authentication -> URL Configuration**, confirm **Site URL** is `https://leadorbit-tsaf.onrender.com` and Redirect URLs include `/auth/callback`, `/verify-email`, `/reset-password`, `/accept-invite`.
- **Evidence to Capture**: Screenshot of successful login landing on `/app/<orgId>/dashboard` + Network response of `/api/v1/auth/providers`.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 2 — Email Verification and Password Reset

### `TC-02`: Email Verification, Forgot Password & Anti-Enumeration `[EXTERNAL CONFIG REQUIRED: Supabase Email / Resend]`
- **Feature**: Verification flow, password recovery link, anti-enumeration on unknown emails, and session invalidation after password change.
- **Exact URLs**:
  - `https://leadorbit-tsaf.onrender.com/verify-email`
  - `https://leadorbit-tsaf.onrender.com/forgot-password`
  - `https://leadorbit-tsaf.onrender.com/reset-password`
- **Navigation Steps**:
  1. Open `/forgot-password`, enter an **unregistered** synthetic email (`nonexistent.qa.9999@example.com`), submit, and note the exact banner text and Network payload.
  2. Repeat on `/forgot-password` with Account A (`qa.owner+<YYYYMMDD>@yourdomain.com`).
  3. Open the recovery email link -> lands on `/reset-password` -> set a new strong password.
  4. Sign in on `/login` with the **old** password (must fail), then with the **new** password (must succeed).
- **Buttons to Click**: **Send reset link** -> email recovery link -> **Update password** -> **Sign in**.
- **Synthetic Test Data**:
  - Unknown email: `nonexistent.qa.9999@example.com`
  - Account A new password: `LeadOrbitQA!2026#A2`
- **Expected Result**:
  - UI message and API response for unknown vs existing email are identical (no email enumeration, no `resetUrl` leaked).
  - Recovery link resets password cleanly; old password is rejected (`401`); new password logs in.
- **Failure Indicators**:
  - Different error message for unknown email vs registered email.
  - Recovery email link redirects to `localhost` instead of `https://leadorbit-tsaf.onrender.com/reset-password`.
- **Troubleshooting**:
  - Verify Supabase Dashboard -> **Authentication -> URL Configuration -> Redirect URLs** includes `https://leadorbit-tsaf.onrender.com/reset-password` and `https://leadorbit-tsaf.onrender.com/verify-email`.
  - Check spam folder or Supabase Auth SMTP / Resend logs if email is delayed.
- **Evidence to Capture**: Screenshot of `/forgot-password` generic confirmation + successful sign-in after password reset.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 3 — MFA and Recovery Codes

### `TC-03`: TOTP Enrollment, Recovery Codes (8 Single-Use), Login Challenge & Org MFA Policy
- **Feature**: TOTP QR/secret setup, 8 BCrypt-hashed single-use recovery codes, MFA login challenge (`/mfa`), recovery-code login, code rotation, and org MFA policy (`optional` / `admins` / `all`).
- **Exact URLs**:
  - Security settings: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings/security`
  - MFA challenge: `https://leadorbit-tsaf.onrender.com/mfa`
- **Navigation Steps**:
  1. Logged in as Account A, open **Settings -> Security** (`/app/<orgId>/settings/security`).
  2. Click **Enable MFA** (or **Set up authenticator**), scan QR / copy secret into Google Authenticator / 1Password, enter the 6-digit TOTP code, and confirm.
  3. Confirm **8 recovery codes** are displayed once and remaining count shows **8** (NOT 10). Save code #1 temporarily for testing.
  4. Sign out and log back in as Account A -> redirected to `/mfa` -> verify using a live 6-digit TOTP code.
  5. Sign out again, log back in -> on `/mfa`, choose **Use recovery code** and submit code #1 -> succeeds and remaining recovery codes decrements to **7**.
  6. Sign out and attempt to reuse code #1 -> must be **rejected** (`401`/`400`).
  7. Back in **Settings -> Security**, click **Regenerate recovery codes** -> verify 8 fresh codes are issued; optionally test setting **Organization MFA Policy** to `admins` and then back to `optional`.
- **Buttons to Click**: **Set up MFA** -> **Verify & Enable** -> **Use recovery code** -> **Regenerate recovery codes** -> **Save policy**.
- **Synthetic Test Data**: Live 6-digit TOTP from authenticator app + single-use recovery code #1.
- **Expected Result**:
  - Exactly **8** recovery codes generated; counter accurately reflects `8` -> `7` after single use; replayed code rejected; stale banner clears on regeneration.
  - Org MFA policy persists across page refresh.
- **Failure Indicators**:
  - Counter shows `10` instead of `8`, or same recovery code works twice.
  - `/mfa` redirects in a loop or returns `500`.
- **Troubleshooting**:
  - Ensure device clock is synced (TOTP is time-based).
  - Verify migration `20261226120000_lo_auth_gaps` is applied (`lo_mfa_recovery_codes` table & `lo_orgs.mfa_policy` column exist).
- **Evidence to Capture**: Screenshot of Security Settings showing MFA active + remaining recovery code count (`8`, then `7`).
- **Status**: [ ] Pass  [ ] Fail

---

## Module 4 — Organization Creation and Switching

### `TC-04`: Multi-Org Creation, Owner Auto-Assignment & Org Switcher
- **Feature**: Creating multiple organizations under one user account and switching cleanly between tenant workspaces.
- **Exact URLs**:
  - Onboarding / Org Creation: `https://leadorbit-tsaf.onrender.com/onboarding`
  - Workspace Dashboard: `https://leadorbit-tsaf.onrender.com/app/<orgId>/dashboard`
- **Navigation Steps**:
  1. Logged in as Account A, create `QA Sandbox Alpha` via `/onboarding` (or the top-bar **Create organization** action).
  2. Create a second org `QA Disposable Delete Me` under Account A.
  3. Use the workspace/org switcher in the sidebar/header to toggle between `QA Sandbox Alpha` and `QA Disposable Delete Me`.
- **Buttons to Click**: **Create workspace / Create organization** -> Org Switcher dropdown -> select target org.
- **Synthetic Test Data**:
  - Org 1: `QA Sandbox Alpha`
  - Org 2: `QA Disposable Delete Me`
- **Expected Result**:
  - URL updates cleanly to `/app/<newOrgId>/dashboard`.
  - Account A is automatically assigned `Owner` (`organization_owner`) in both orgs.
  - Data shown in each workspace belongs strictly to the active `<orgId>`.
- **Failure Indicators**:
  - Blank dashboard, 403 immediately after creating an org, or stale org name shown after switching.
- **Troubleshooting**:
  - Check `GET /api/v1/auth/me` in Network tab returns both orgs with `role: "owner"`.
- **Evidence to Capture**: Screenshot of Org Switcher listing both QA orgs.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 5 — Organization Profile

### `TC-05`: Edit Organization Name, Unique Slug, Logo URL & Business Type
- **Feature**: Updating org profile metadata and enforcing case-insensitive unique active slugs.
- **Exact URL**: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings`
- **Navigation Steps**:
  1. Open **Settings** on `QA Sandbox Alpha`.
  2. Fill in Organization Name, Slug, Business Type, and Logo URL, then save and hard-reload (`Cmd/Ctrl + R`).
  3. Switch to `QA Disposable Delete Me` -> **Settings** -> attempt to save the **exact same slug** (`qa-sandbox-alpha-<YYYYMMDD>`).
- **Buttons to Click**: **Save changes** / **Save profile**.
- **Synthetic Test Data**:
  - Name: `QA Sandbox Alpha`
  - Slug: `qa-sandbox-alpha-<YYYYMMDD>`
  - Business Type: `Real Estate Agency`
  - Logo URL: `https://leadorbit-tsaf.onrender.com/favicon.ico`
- **Expected Result**:
  - First org saves (`200`) and persists all 4 fields after reload.
  - Duplicate slug on second org is rejected with **409 Conflict** and clear inline error message (never `500`).
- **Failure Indicators**:
  - Fields reset to empty after reload, or duplicate slug throws a generic `500`.
- **Troubleshooting**:
  - Verify `20261226160000_lo_org_invitation_profile` applied (`lo_orgs_slug_uidx` partial unique index).
- **Evidence to Capture**: Screenshot of saved profile after reload + 409 conflict toast on duplicate slug.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 6 — Invitations and Acceptance

### `TC-06`: Single Invite, Resend, Revoke, Duplicate Protection & Single-Use Acceptance
- **Feature**: First-class invitation lifecycle (`pending` -> `accepted` / `revoked`), SHA-256 single-use token, 7-day expiry, and routing to newly joined org.
- **Exact URLs**:
  - Manage Users & Invites: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings/users`
  - Accept Invite Page: `https://leadorbit-tsaf.onrender.com/accept-invite?token=<token>`
- **Navigation Steps**:
  1. As Account A (Owner of `QA Sandbox Alpha`), open **Settings -> Users**.
  2. Send an invite to Account B (`qa.member+<YYYYMMDD>@yourdomain.com`) with role **Admin**.
  3. Attempt to invite the **same email** again while pending -> verify duplicate conflict (`409`).
  4. Send a second invite to `qa.revoked+<YYYYMMDD>@yourdomain.com` with role **Analyst** -> click **Resend** (rotates token) -> then click **Revoke**.
  5. Open Account B's invite link (`/accept-invite?token=...`) in a separate browser/incognito profile, sign up or sign in as Account B, and click **Accept invitation**.
  6. Try opening the **same** invite URL a second time (and try the revoked invite URL).
- **Buttons to Click**: **Invite member** / **Send invite** -> **Resend** -> **Revoke** -> **Accept invitation**.
- **Synthetic Test Data**:
  - Invite 1: `qa.member+<YYYYMMDD>@yourdomain.com` (Role: `Admin`)
  - Invite 2 (to revoke): `qa.revoked+<YYYYMMDD>@yourdomain.com` (Role: `Analyst`)
- **Expected Result**:
  - Invite 1 appears in Pending Invitations; duplicate invite returns `409`.
  - Accepting Invite 1 adds Account B to `QA Sandbox Alpha` as `Admin` and routes straight to `/app/<alphaOrgId>/dashboard`.
  - Re-using the accepted token or opening the revoked token returns an invalid/expired/revoked error (single-use enforced).
- **Failure Indicators**:
  - Invite email not delivered (check `RESEND_API_KEY` / `EMAIL_FROM` on Render), wrong org redirect after acceptance, or token accepted twice.
- **Troubleshooting**:
  - If email doesn't arrive within 2 minutes, check Render `leadorbit-tsaf` env vars for `RESEND_API_KEY` and verified sender `EMAIL_FROM` (and check spam folder).
- **Evidence to Capture**: Screenshot of Pending Invitations list + Account B successfully landed in `QA Sandbox Alpha`.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 7 — Ownership Transfer and Last-Owner Protection

### `TC-07`: Sole-Owner Removal Guard & Controlled Ownership Transfer
- **Feature**: Prevents locking an organization out of Owner privileges and transfers ownership cleanly between active members.
- **Exact URL**: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings/users`
- **Navigation Steps**:
  1. As Account A (sole Owner of `QA Sandbox Alpha`), attempt to demote/remove/deactivate yourself -> must be blocked (`400`/`409`).
  2. Logged in as Account B (`Admin`), attempt to demote, deactivate, or remove Account A (`Owner`) -> must be blocked (`403`).
  3. Logged back in as Account A, click **Transfer ownership** to Account B (`qa.member+<YYYYMMDD>@yourdomain.com`) and confirm.
  4. Verify Account B is now `Owner` and Account A is downgraded cleanly (e.g., `Admin`).
  5. As Account B, transfer ownership **back** to Account A so Account A remains Owner for remaining QA modules.
- **Buttons to Click**: **Transfer ownership** -> **Confirm transfer**.
- **Synthetic Test Data**: Account A <-> Account B inside `QA Sandbox Alpha`.
- **Expected Result**:
  - Last Owner cannot be removed/demoted; Admin cannot touch Owner; transfer updates roles atomically and reflects immediately on reload.
- **Failure Indicators**:
  - Org left with 0 owners, or Admin able to demote Owner.
- **Troubleshooting**:
  - Verify `POST /api/v1/orgs/<orgId>/rbac/transfer-ownership` response in Network tab.
- **Evidence to Capture**: Screenshot of last-owner protection alert + successful ownership transfer back to Account A.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 8 — All RBAC Roles and Permissions

### `TC-08`: System Roles Matrix (All 7 Roles) & Custom Role Creation / Deletion Guard
- **Feature**: Verifies all 7 system roles (`Owner`, `Admin`, `Marketing Manager`, `CRM Manager`, `Sales Manager`, `Sales Executive`, `Analyst`) plus custom role safe-delete (`409` when assigned).
- **Exact URLs**:
  - Users: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings/users`
  - Roles: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings/roles`
  - Permissions Matrix: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings/permissions`
- **Navigation Steps**:
  1. Open **Settings -> Roles** as Account A (`Owner`) and confirm all 7 system roles are listed:
     - **Owner** (`organization_owner`): Full access including ownership transfer, billing, org deletion.
     - **Admin** (`admin`): User/team/settings management; cannot delete org or demote Owner.
     - **Marketing Manager** (`marketing_manager`): Campaigns, Meta, Creative Studio; blocked from user/role admin & billing mutations (`403`).
     - **CRM Manager** (`crm_manager`): Leads, CRM, pipelines; blocked from Meta/billing/RBAC admin (`403`).
     - **Sales Manager** (`sales_manager`): Team leads & sales workspace; blocked from RBAC/org settings mutations (`403`).
     - **Sales Executive** (`sales_executive`): Assigned leads & sales copilot only; blocked from settings/campaigns/billing (`403`).
     - **Analyst** (`analyst`): Read-only dashboard/reports/analytics; blocked from write mutations (`403`).
  2. In **Settings -> Users**, switch Account B's role through at least **Analyst**, **Marketing Manager**, **CRM Manager**, **Sales Manager**, **Sales Executive**, and **Admin**; in Account B's browser, reload and verify sidebar visibility + attempting a forbidden route (e.g., `/settings/roles` as `Analyst`) redirects to `/unauthorized` or returns `403`.
  3. As Account A, in **Settings -> Roles**, create a custom role `QA Custom Reviewer` with read-only permissions, assign it to Account B, then click **Delete role** on `QA Custom Reviewer` -> must fail with **409 Conflict** while assigned. Reassign Account B back to `Admin`, then delete `QA Custom Reviewer` -> succeeds.
- **Buttons to Click**: **Role dropdown** (per user) -> **Create custom role** -> **Delete role**.
- **Synthetic Test Data**: Custom role name `QA Custom Reviewer`.
- **Expected Result**:
  - Role dropdown updates in a controlled manner without stale values.
  - Each role enforces exact allow/deny boundaries on UI and API (`403` on unauthorized mutations).
  - Assigned custom role cannot be deleted (`409`); unassigned custom role deletes cleanly.
- **Failure Indicators**:
  - `Analyst` or `Sales Executive` can edit org settings, roles, or billing; or deleting an assigned custom role succeeds/locks out the member.
- **Troubleshooting**:
  - Refresh Account B's session after role change so UI fetches updated `/api/v1/orgs/<orgId>/rbac/me`.
- **Evidence to Capture**: Screenshot of **Settings -> Roles** showing all 7 system roles + `/unauthorized` screen for `Analyst` on `/settings/roles`.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 9 — Team Creation and Management

### `TC-09`: Team CRUD, Member Assignment, Team Manager Designation & Deactivation Cleanup
- **Feature**: Organization-scoped teams, assigning a team manager (`lo_teams.manager_user_id`), and verifying team membership never grants org-level permissions.
- **Exact URL**: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings/teams` (and `/app/<orgId>/team`)
- **Navigation Steps**:
  1. As Account A (`Owner` of `QA Sandbox Alpha`), open **Settings -> Teams**.
  2. Click **Create team** (`QA North Sales Team`) and add Account B as a member.
  3. Set Account B as the **Team Manager** -> save -> reload page and confirm Account B persists as manager.
  4. Verify that setting Account B (if given `Analyst` role) as team member/manager does **not** grant org-admin permissions.
  5. Clear/change the Team Manager or remove Account B from the team, then test deleting a throwaway team `QA Temp Team`.
- **Buttons to Click**: **Create team** -> **Add member** -> **Set manager** / **Save** -> **Remove** / **Delete team**.
- **Synthetic Test Data**: Team name `QA North Sales Team`, description `Synthetic QA sales pod`.
- **Expected Result**:
  - Team persists with designated manager; clearing manager sets `manager_user_id = NULL` cleanly; removing/deactivating a user cleans up team manager assignment without `500`.
- **Failure Indicators**:
  - Team manager disappears on refresh, or `500` when creating/updating team.
- **Troubleshooting**:
  - Verify `20261226170000_lo_team_manager` applied (`lo_teams.manager_user_id` column + `lo_teams_manager_idx`).
- **Evidence to Capture**: Screenshot of `QA North Sales Team` with Account B listed as Manager after page reload.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 10 — Cross-Tenant Isolation

### `TC-10`: Strict Org A vs Org B Tenant Boundary Check
- **Feature**: Guarantees zero cross-org data leakage across UI routes and REST APIs.
- **Exact URLs**:
  - Org A: `https://leadorbit-tsaf.onrender.com/app/<alphaOrgId>/dashboard`
  - Org B: `https://leadorbit-tsaf.onrender.com/app/<betaOrgId>/dashboard`
- **Navigation Steps**:
  1. In a separate incognito window, sign up/sign in as Account C (`qa.otherorg+<YYYYMMDD>@yourdomain.com`) and create `QA Sandbox Beta` (note `<betaOrgId>`).
  2. Copy `<alphaOrgId>` (from Account A's URL) and paste `https://leadorbit-tsaf.onrender.com/app/<alphaOrgId>/settings/users` and `https://leadorbit-tsaf.onrender.com/app/<alphaOrgId>/leads` into Account C's browser.
  3. Open DevTools -> Network tab on Account C and verify API calls to `/api/v1/orgs/<alphaOrgId>/...` (profile, invitations, leads, billing, teams, Meta) return **HTTP 403 Forbidden** (or **404** for foreign entity IDs under `<betaOrgId>`).
- **Buttons to Click**: Direct URL navigation in Account C's authenticated browser.
- **Synthetic Test Data**: Account C (`QA Sandbox Beta`) attempting to view `<alphaOrgId>`.
- **Expected Result**:
  - Account C sees `/unauthorized` or access denied; zero leads, members, invitations, or settings from `QA Sandbox Alpha` ever render or return in JSON.
- **Failure Indicators**:
  - Any `200 OK` response returning Org A data to Account C.
- **Troubleshooting**:
  - Immediately treat any `200 OK` cross-tenant leak as a P0 release blocker and execute Tier 1 Render rollback.
- **Evidence to Capture**: Screenshot of DevTools Network showing `403` when Account C requests `<alphaOrgId>`.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 11 — Organization Soft Deletion

### `TC-11`: Disposable Org Soft Delete & Post-Deletion Access Block `[USE DISPOSABLE QA ORG ONLY]`
- **Feature**: Soft-deleting an org (`deleted_at`, `deleted_by`) hides it from members, blocks API access, and frees its unique slug for reuse.
- **Exact URL**: `https://leadorbit-tsaf.onrender.com/app/<disposableOrgId>/settings`
- **Safety Warning**: **ONLY run this on `QA Disposable Delete Me` — NEVER on a real organization or `QA Sandbox Alpha`.**
- **Navigation Steps**:
  1. Switch to `QA Disposable Delete Me` as Account A (`Owner`).
  2. Set its slug to `qa-disposable-slug-<YYYYMMDD>` and save.
  3. Scroll to **Danger Zone -> Delete organization**, enter the confirmation prompt, and confirm deletion.
  4. Verify `QA Disposable Delete Me` disappears from the Org Switcher.
  5. Paste `https://leadorbit-tsaf.onrender.com/app/<disposableOrgId>/dashboard` directly into the address bar -> must be blocked (`403`/`404` or redirect away).
- **Buttons to Click**: **Delete organization** -> **Confirm delete**.
- **Synthetic Test Data**: Org `QA Disposable Delete Me`, slug `qa-disposable-slug-<YYYYMMDD>`.
- **Expected Result**:
  - Org is soft-deleted (`deleted_at` populated, historical rows preserved in DB), removed from `/api/v1/auth/me`, and direct API access to `<disposableOrgId>` is denied.
- **Failure Indicators**:
  - Deleted org remains selectable in switcher or still loads dashboard data.
- **Troubleshooting**:
  - Verify `lo_is_organization_member` and `lo_orgs_slug_uidx` in `20261226160000_lo_org_invitation_profile` are active.
- **Evidence to Capture**: Screenshot of Org Switcher after deletion showing `QA Disposable Delete Me` gone.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 12 — Meta and Facebook Integration

### `TC-12`: Meta Connect Page, OAuth Start URL & Compliance Pages `[NON-DESTRUCTIVE ON LIVE PROD]`
- **Feature**: Verifies existing Meta/Facebook OAuth connect flow, connected assets display, and public Meta compliance endpoints remain intact after PR #33.
- **Exact URLs**:
  - Integrations / Meta: `https://leadorbit-tsaf.onrender.com/app/<orgId>/meta`
  - Public compliance pages: `https://leadorbit-tsaf.onrender.com/privacy`, `https://leadorbit-tsaf.onrender.com/terms`, `https://leadorbit-tsaf.onrender.com/data-deletion`
- **Safety Warning**: **Do NOT click Disconnect on any live customer Meta connection.**
- **Navigation Steps**:
  1. Open `/privacy`, `/terms`, and `/data-deletion` in an incognito window (must load without login).
  2. Logged into `QA Sandbox Alpha` as Owner, open `/app/<alphaOrgId>/meta` and click **Connect Meta** (verify redirect opens Facebook OAuth dialog with valid `redirect_uri=https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback`; you may cancel without authorizing if you don't have a test FB ad account).
  3. On an existing connected org (read-only view), confirm previously linked Page / Ad Account / Pixel metadata still loads without errors.
- **Buttons to Click**: **Connect Meta** (verify OAuth redirect opens cleanly).
- **Synthetic Test Data**: None required for read-only verification.
- **Expected Result**:
  - Public legal/data-deletion pages return HTTP 200 without auth.
  - Meta integration screen loads cleanly with zero `401`/`403`/`500` errors; live Meta OAuth redirect starts cleanly (not demo mode).
- **Failure Indicators**:
  - Demo connect appears in production, or existing Meta connections fail to decrypt/load.
- **Troubleshooting**:
  - Confirm `META_ADS_DEMO_MODE=false`, `META_ADS_APP_ID`, `META_ADS_APP_SECRET`, `META_ADS_LOGIN_CONFIG_ID`, and `TOKEN_ENCRYPTION_KEY` are set on Render `leadorbit-tsaf`.
- **Evidence to Capture**: Screenshot of `/app/<orgId>/meta` loaded cleanly + `/data-deletion` HTTP 200.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 13 — Instagram Integration

### `TC-13`: Instagram Account Visibility & Comments / Reels Views `[EXTERNAL CONFIG REQUIRED: Connected IG Business Account]`
- **Feature**: Verifies Instagram business asset visibility, comment reply workspace, and Meta Reels flows remain regression-free.
- **Exact URLs**:
  - Meta/IG Assets: `https://leadorbit-tsaf.onrender.com/app/<orgId>/meta`
  - Comments: `https://leadorbit-tsaf.onrender.com/app/<orgId>/comments`
- **Navigation Steps**:
  1. Open `/app/<orgId>/comments` on an org (or `QA Sandbox Alpha`).
  2. Verify the page renders cleanly without console/API `500` errors (empty state with connect CTA if no IG account is linked on `QA Sandbox Alpha`, or live IG comments if inspecting an already-connected org read-only).
- **Buttons to Click**: Sidebar **Comments** (and **Refresh** if connected).
- **Synthetic Test Data**: Read-only verification on live connected orgs; empty-state verification on `QA Sandbox Alpha`.
- **Expected Result**:
  - Page renders with zero `500` errors; RBAC allows `Owner`/`Admin`/`Marketing Manager` and blocks `Analyst` from posting comment replies.
- **Failure Indicators**:
  - Unhandled error boundary, `500` from `/api/v1/orgs/<orgId>/comments`, or broken sidebar link.
- **Troubleshooting**:
  - Check Render logs if Instagram Graph API token expired on an older connected org.
- **Evidence to Capture**: Screenshot of `/app/<orgId>/comments` clean render.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 14 — WhatsApp Integration

### `TC-14`: WhatsApp Configuration & Lead Click-to-WhatsApp Actions
- **Feature**: Verifies WhatsApp phone/deep-link formatting and campaign/CRM WhatsApp options work without regression.
- **Exact URLs**:
  - Settings / Brand Phone: `https://leadorbit-tsaf.onrender.com/app/<orgId>/settings`
  - Leads / CRM: `https://leadorbit-tsaf.onrender.com/app/<orgId>/leads` and `/app/<orgId>/crm`
- **Navigation Steps**:
  1. In `QA Sandbox Alpha` -> **Settings**, configure a synthetic test phone number (e.g., `+919800000001`) under Brand Kit / WhatsApp contact and save.
  2. Open a synthetic QA lead in `/app/<alphaOrgId>/leads` (created in `TC-16`) and click the **WhatsApp** action link (inspect target `https://wa.me/...` URL without messaging a real number).
- **Buttons to Click**: **Save brand kit** -> **WhatsApp** action icon on synthetic lead.
- **Synthetic Test Data**: Phone `+919800000001`.
- **Expected Result**:
  - Brand phone saves cleanly (`canEditBrand` works for `Owner`/`Admin`/`Marketing Manager`) and WhatsApp deep link formats normalized E.164 digits without crashing.
- **Failure Indicators**:
  - `403` when `Owner`/`Marketing Manager` edits Brand Kit, or broken/undefined `wa.me` link.
- **Troubleshooting**:
  - Verify `organization.settings.manage` or `ads.manage_creatives` permission is present on the active role.
- **Evidence to Capture**: Screenshot of Brand Kit phone saved + valid `wa.me` href on synthetic lead.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 15 — Campaign Management

### `TC-15`: Campaign List, Draft Proposal & Launch Wizard `[DRAFT ONLY — DO NOT PUBLISH LIVE AD SPEND]`
- **Feature**: Verifies Campaigns list, Launch Wizard draft creation, and campaign detail pages remain regression-free.
- **Exact URLs**:
  - Campaigns: `https://leadorbit-tsaf.onrender.com/app/<orgId>/campaigns`
  - Launch Wizard: `https://leadorbit-tsaf.onrender.com/app/<orgId>/wizard`
- **Safety Warning**: **Save as Draft ONLY — do not click Publish to spend real ad budget.**
- **Navigation Steps**:
  1. In `QA Sandbox Alpha` as Account A (`Owner` or `Marketing Manager`), open `/app/<alphaOrgId>/campaigns`.
  2. Open `/app/<alphaOrgId>/wizard`, enter synthetic campaign details, advance through steps, and **Save Draft**.
  3. Return to `/app/<alphaOrgId>/campaigns` and verify the draft appears and reloads cleanly.
- **Buttons to Click**: **New campaign** / **Launch Wizard** -> **Next** -> **Save draft**.
- **Synthetic Test Data**:
  - Campaign name: `QA Synthetic Spring Apartments Draft`
  - Daily budget: `500`
  - Objective: `Lead Generation`
  - Target city: `Bengaluru`
- **Expected Result**:
  - Draft persists under `QA Sandbox Alpha`, does not appear under `QA Sandbox Beta`, and zero `500` errors occur.
- **Failure Indicators**:
  - Wizard fails to save draft (`401`/`403`/`500`) or draft leaks across orgs.
- **Troubleshooting**:
  - Check Network tab for `/api/v1/orgs/<orgId>/campaigns` or `/drafts` status codes.
- **Evidence to Capture**: Screenshot of saved draft listed on `/app/<alphaOrgId>/campaigns`.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 16 — Lead Ingestion and CRM

### `TC-16`: Public Landing Page Lead Capture, CRM Listing, Stage Update & Activity Log
- **Feature**: Verifies public form lead ingestion, CRM pipeline view, lead activity notes, and tenant-scoped lead visibility.
- **Exact URLs**:
  - Leads: `https://leadorbit-tsaf.onrender.com/app/<orgId>/leads`
  - CRM: `https://leadorbit-tsaf.onrender.com/app/<orgId>/crm`
  - Public Landing Page (if created): `https://leadorbit-tsaf.onrender.com/p/<orgId>/<slug>`
- **Navigation Steps**:
  1. In `QA Sandbox Alpha`, open `/app/<alphaOrgId>/leads` and create a synthetic lead (or submit a test public landing page form if published for `QA Sandbox Alpha`).
  2. Open `/app/<alphaOrgId>/crm`, locate the synthetic lead, update its stage (e.g., `New` -> `Contacted`), and add a note.
  3. Reload the page and confirm the updated stage and note persist.
  4. Verify Account C (`QA Sandbox Beta`) **cannot** see this lead.
- **Buttons to Click**: **Add lead** -> **Save** -> Stage selector -> **Add note**.
- **Synthetic Test Data**:
  - Lead name: `QA Synthetic Buyer`
  - Email: `qa.lead.synthetic@example.com`
  - Phone: `+919800000002`
  - Note: `Synthetic QA call logged`
- **Expected Result**:
  - Lead appears immediately in Leads & CRM, stage and activity note persist across reload, and cross-tenant isolation holds.
- **Failure Indicators**:
  - `500` on lead creation/update or missing lead after reload.
- **Troubleshooting**:
  - Inspect `/api/v1/orgs/<orgId>/leads` response in DevTools Network.
- **Evidence to Capture**: Screenshot of `QA Synthetic Buyer` in `/app/<alphaOrgId>/crm` with updated stage and note.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 17 — Creative Studio

### `TC-17`: Creative Studio Workspace, Asset Library & AI Job Check `[NON-DESTRUCTIVE / LOW-COST CHECK]`
- **Feature**: Verifies Creative Studio UI loads, brand kit integrates, and AI generation/asset endpoints remain functional.
- **Exact URL**: `https://leadorbit-tsaf.onrender.com/app/<orgId>/studio`
- **Navigation Steps**:
  1. In `QA Sandbox Alpha`, open `/app/<alphaOrgId>/studio`.
  2. Verify Studio tabs/models load without `500` errors or Cloudflare polling errors.
  3. *(Optional if AI provider key is configured)* Run one lightweight copy/image preview with a synthetic prompt and confirm job polling completes and AI usage records cleanly.
- **Buttons to Click**: Sidebar **Creative Studio** -> *(optional)* **Generate**.
- **Synthetic Test Data**: Prompt: `Modern sunlit apartment balcony architectural showcase, clean editorial style`.
- **Expected Result**:
  - Studio workspace renders cleanly; model capabilities load (`200`); any generated asset attaches strictly to `QA Sandbox Alpha`.
- **Failure Indicators**:
  - Infinite loading spinner, `403` for `Owner`/`Marketing Manager`, or `500` on `/api/v1/orgs/<orgId>/studio/*`.
- **Troubleshooting**:
  - If AI generation shows provider-not-configured message, check `lo_ai_credentials` / AI API keys on Render (this is an external credential state, not a PR #33 regression).
- **Evidence to Capture**: Screenshot of `/app/<alphaOrgId>/studio` loaded cleanly.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 18 — Analytics

### `TC-18`: Dashboard KPIs, Reports & Analyst Read-Only Verification
- **Feature**: Verifies Dashboard, Reports, and Analyst views load cleanly and enforce read-only access for the `Analyst` role.
- **Exact URLs**:
  - Dashboard: `https://leadorbit-tsaf.onrender.com/app/<orgId>/dashboard`
  - Reports: `https://leadorbit-tsaf.onrender.com/app/<orgId>/reports`
  - Analyst: `https://leadorbit-tsaf.onrender.com/app/<orgId>/analyst`
- **Navigation Steps**:
  1. As Account A (`Owner`), visit `/dashboard`, `/reports`, and `/analyst` in `QA Sandbox Alpha`.
  2. Confirm charts, KPI cards, and date filters render cleanly without console errors.
  3. Switch Account B to `Analyst` (from `TC-08`) and verify Account B can view `/dashboard`, `/reports`, and `/analyst` cleanly while write/admin controls are hidden or return `403`.
- **Buttons to Click**: Sidebar **Dashboard** -> **Reports** -> **Analyst** -> date range filter.
- **Synthetic Test Data**: None required (reads `QA Sandbox Alpha` synthetic records).
- **Expected Result**:
  - All 3 analytics views return HTTP 200 with zero broken queries or console errors; `Analyst` has read-only visibility.
- **Failure Indicators**:
  - SQL/API `500` errors on analytics endpoints or `403` for `Analyst` reading `/reports`.
- **Troubleshooting**:
  - Check Network tab for `/api/v1/orgs/<orgId>/analytics/*` or `/reports/*`.
- **Evidence to Capture**: Screenshot of `/app/<alphaOrgId>/reports` rendered cleanly.
- **Status**: [ ] Pass  [ ] Fail

---

## Module 19 — Billing and Subscription Behavior

### `TC-19`: Subscription Plan Display, Seat Quota Enforcement & RBAC Protection `[NO REAL CHARGES]`
- **Feature**: Verifies Billing & Plans view, seat-limit enforcement (active members + pending invitations), and that non-billing roles cannot mutate subscriptions.
- **Exact URL**: `https://leadorbit-tsaf.onrender.com/app/<orgId>/billing`
- **Safety Warning**: **Do NOT submit real payment cards or upgrade/cancel live customer subscriptions.**
- **Navigation Steps**:
  1. As Account A (`Owner` of `QA Sandbox Alpha`), open `/app/<alphaOrgId>/billing`.
  2. Verify current plan (`Free` / default starter plan from `lo_plans`), usage meters, and seat quota count render accurately (matches active members + pending invites).
  3. As Account B (set to `Marketing Manager` or `Analyst`), visit `/app/<alphaOrgId>/billing` -> verify read-only or restricted billing mutation protection (`403` on any plan-change API attempt).
  4. *(Optional seat-quota check)* On `QA Sandbox Alpha`, verify inviting members beyond the plan's seat limit is rejected cleanly with a clear quota message (never `500`).
- **Buttons to Click**: Sidebar **Billing**.
- **Synthetic Test Data**: `QA Sandbox Alpha` default subscription row.
- **Expected Result**:
  - Billing page renders plan cards and accurate usage/seat counters; non-authorized roles cannot mutate billing; existing customer `lo_subscriptions` remain untouched.
- **Failure Indicators**:
  - Missing plan details, `500` from `/api/v1/orgs/<orgId>/billing`, or non-Owner/non-billing role able to change plan.
- **Troubleshooting**:
  - Confirm `lo_plans` (3 rows) and `lo_subscriptions` rows are intact in `kqmuxocbmtydkxdvmypy`.
- **Evidence to Capture**: Screenshot of `/app/<alphaOrgId>/billing` showing current plan and usage meters.
- **Status**: [ ] Pass  [ ] Fail

---

## Post-QA Cleanup Checklist

After completing manual QA:
- [ ] Keep `QA Sandbox Alpha` / `QA Sandbox Beta` isolated (or soft-delete them once verified so your workspace list stays tidy).
- [ ] Rotate/referrer-restrict the browser Google Maps key previously removed from `frontend/.env.example` in Google Cloud Console.
- [ ] Configure Cloudflare edge rate-limiting rules on `/api/v1/auth/*` and `/api/v1/orgs/*/invitations*` if scaling beyond a single instance.
