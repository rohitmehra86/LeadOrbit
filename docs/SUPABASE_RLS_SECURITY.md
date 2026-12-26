# Supabase RLS and database security

LeadOrbit identity is a Supabase Auth session in production, mapped to `lo_users.id`. Organization authorization still uses LeadOrbit membership and permission checks, not `auth.uid()`. The Java API is the authorization path for application traffic. The database still protects direct table access.

## Existing posture

Sensitive `lo_*` tables already enable row level security. The public exceptions are published landing-page reads and public lead-form inserts. There is no general SELECT policy for leads, members, or Meta tokens.

## New RBAC tables

Migration `20261224120000_lo_rbac.sql` enables and forces RLS on:

- `lo_permissions`, `lo_roles`, `lo_role_permissions`, `lo_member_roles`
- `lo_teams`, `lo_team_members`, `lo_member_ad_accounts`
- `lo_approval_policies`, `lo_approval_requests`, `lo_approval_actions`
- `lo_platform_support`, `lo_support_access_grants`, `lo_mfa_challenges`

Migration `20261224153000_lo_lead_shares.sql` also enables and forces RLS on `lo_lead_shares`.

Migration `20261226120000_lo_auth_gaps.sql` adds `lo_orgs.mfa_policy` and enables and forces RLS on hashed `lo_mfa_recovery_codes`. Recovery codes stay server-only.

Migration `20261226160000_lo_org_invitation_profile.sql` adds organization profile and soft-delete columns (`lo_orgs`), enables and forces RLS on `lo_org_invitations` (storing SHA-256 hashed tokens only), and updates `lo_is_organization_member`, `lo_is_organization_owner`, and `lo_has_permission` to exclude soft-deleted organizations (`o.deleted_at IS NULL`) and soft-deleted roles (`r.deleted_at IS NULL`).

Migration `20261226170000_lo_team_manager.sql` adds `lo_teams.manager_user_id` on the already RLS-forced `lo_teams` table.

No SELECT policy is granted to `anon` or `authenticated`. Direct reads stay denied.

## Helper functions

- `lo_is_organization_member`
- `lo_is_organization_owner`
- `lo_has_permission`
- `lo_is_team_member`
- `lo_lead_shared_with`
- `lo_can_access_lead`
- `lo_can_access_ad_account`

These functions are `SECURITY DEFINER` with `search_path = public`. Execute is revoked from `PUBLIC`.

## Runtime assumption

The Spring Boot service connects with database credentials that can read and write `lo_*` tables. RLS is not the enforcement path for those JDBC calls. `AuthorizationService` enforces membership, permission, and scope before queries run.

Do not expose the service-role key or database password to the browser.
