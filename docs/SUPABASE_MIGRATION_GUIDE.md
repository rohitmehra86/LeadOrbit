# Supabase migration guide

## New migrations

`database/supabase/migrations/20261224120000_lo_rbac.sql`

It adds MFA and deactivation columns, RBAC tables, the permission catalog, helper functions, and deny-by-default RLS. It does not drop existing tables or rewrite earlier migrations.

`database/supabase/migrations/20261224153000_lo_lead_shares.sql`

It adds `lo_lead_shares` and updates `lo_can_access_lead` so a lead is visible when it is shared with the caller or one of the caller's teams. `EXPLICITLY_SHARED` no longer falls back to assigned-only.

`database/supabase/migrations/20261224180000_lo_auth_user_link.sql`

It adds nullable `lo_users.auth_user_id` so an existing LeadOrbit user can be linked to Supabase Auth without changing `lo_org_members`.

`database/supabase/migrations/20261226120000_lo_auth_gaps.sql`

It adds `lo_orgs.mfa_policy` and hashed `lo_mfa_recovery_codes` with forced RLS. It does not change membership or Meta tables.

`database/supabase/migrations/20261226160000_lo_org_invitation_profile.sql`

It adds organization profile and soft-delete columns (`slug`, `logo_url`, `business_type`, `deleted_at`, `deleted_by`) to `lo_orgs`, adds the partial unique slug index, creates `lo_org_invitations` with status/expiry constraints, unique active-email partial index, and forced RLS, and updates `lo_is_organization_member`, `lo_is_organization_owner`, and `lo_has_permission` to ignore soft-deleted organizations and soft-deleted roles.

`database/supabase/migrations/20261226170000_lo_team_manager.sql`

It adds nullable `lo_teams.manager_user_id` (`REFERENCES lo_users(id) ON DELETE SET NULL`) and partial index `lo_teams_manager_idx`.

## Local validation performed

Migrations through `20261226120000_lo_auth_gaps.sql` were previously applied in filename order to a throwaway local Postgres 16 database. The three PR #33 migrations (`20261226120000_lo_auth_gaps.sql`, `20261226160000_lo_org_invitation_profile.sql`, `20261226170000_lo_team_manager.sql`) have been verified for forward-only ordering, FK/index consistency, RLS enforcement, and local H2 test schema parity (`schema-rbac.sql`). Staging and production have **not** been modified.

## Staging procedure

1. Confirm the target is the staging project, not production.
2. Review migration history and confirm `20261226120000_lo_auth_gaps.sql`, `20261226160000_lo_org_invitation_profile.sql`, and `20261226170000_lo_team_manager.sql` (and any earlier pending RBAC migrations) are not already applied.
3. Apply the pending migrations in strict filename order on staging only. Do not apply to production until staging is verified.
4. Start the API so each organization seeds role templates on first access.
5. Sign in as an existing owner, manager, and agent.
6. Confirm owner billing, manager campaigns, and agent assigned-lead visibility.
7. Confirm Meta connect still requires a real signed-in user.
8. Confirm a sales executive cannot export leads or open another organization's data.

## Production procedure

Do not apply this migration to production until staging is verified and deployment is authorized.

1. Take a backup.
2. Confirm the production project ref.
3. Apply only the new forward migration.
4. Deploy the API that understands the new tables.
5. Watch login, lead list, CRM, campaign list, and Meta status for existing organizations.

## Rollback

The migration is additive. Rollback is to leave the new tables in place and redeploy the previous API. Dropping the new tables is unnecessary for rollback and should not be done while the new API is running.

Local H2 uses `backend/src/main/resources/schema-rbac.sql`. That file is for local and test databases only.
