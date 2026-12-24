# Supabase migration guide

## New migration

`database/supabase/migrations/20261224120000_lo_rbac.sql`

It adds MFA and deactivation columns, RBAC tables, the permission catalog, helper functions, and deny-by-default RLS. It does not drop existing tables or rewrite earlier migrations.

## Local validation performed

The full migration directory was applied in filename order to a throwaway local Postgres 16 database. The RBAC migration created 112 permission rows and the helper functions. Staging and production were not changed.

## Staging procedure

1. Confirm the target is the staging project, not production.
2. Review migration history and confirm `20261224120000_lo_rbac.sql` is not already applied.
3. Apply the migration.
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
