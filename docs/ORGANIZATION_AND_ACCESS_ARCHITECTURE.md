# LeadOrbit – Organization, Teams and Access Architecture

## Purpose

LeadOrbit is a multi-tenant SaaS application. One person signs in with one global LeadOrbit account and can work in one or more independent organizations. Each organization is a separate tenant with its own members, teams, roles, integrations, campaigns, leads, creatives, analytics and billing context.

This document describes the current implementation and the organization-management extension in PR #33. It deliberately reuses the existing Supabase authentication, organization membership, RBAC, team and billing foundations.

## 1. Core model

```text
Global User Account
       |
       +---- Organization A (Tenant)
       |       |-- Members and Invitations
       |       |-- Roles and Permissions (RBAC)
       |       |-- Teams and Team Manager
       |       |-- Integrations, Campaigns, Leads, Creatives
       |       |-- Analytics, Reports and Billing
       |
       +---- Organization B (Tenant)
               |-- Independent Members and Roles
               |-- Teams and Team Manager
               |-- Separate Integrations and Business Data
```

A user may belong to multiple organizations and hold a different role in each. Organization membership is the relationship that grants access to a tenant; a client-side organization identifier is never treated as proof of authorization.

## 2. Authentication, organizations and switching

- Supabase Auth remains the identity provider for the global user account.
- Email/password, email confirmation, password recovery, TOTP MFA and the existing auth hardening remain on the current login path.
- Creating an organization creates its first membership as Owner.
- The application session contains the user's organization memberships and roles.
- The organization switcher changes the active organization context.
- Organization-scoped backend endpoints verify the authenticated user and membership/permission on the server.
- Deleted organizations are removed from active membership lists and are rejected by server authorization checks.

Authentication answers **who signed in**. Organization membership answers **which tenant the person can enter**. RBAC answers **which actions the person can perform inside that tenant**.

## 3. Roles and permissions (RBAC)

LeadOrbit already has organization-scoped predefined roles, permission definitions and custom-role support. The system keeps role definitions separate from permission enforcement.

Predefined role codes currently include:
- Owner
- Admin
- Marketing Manager
- CRM Manager
- Sales Manager
- Sales Executive / Member
- Analyst
- Legacy Manager (compatibility)

Permissions are granular and cover organization settings/security, members, teams, billing, integrations, ads/campaigns, creatives, leads/CRM, analytics, reports and AI features. Server-side checks enforce permissions; hiding a button in the UI is not a security boundary.

Owner transfer remains a distinct operation. Existing protections prevent removing the last Owner. Invitation flows cannot grant the Owner role; ownership is transferred through the existing ownership-transfer operation.

## 4. Invitations

The organization invitation extension adds a dedicated invitation record while retaining the current hashed auth-token mechanism for secure one-time links.

Invitation lifecycle:
1. An authorized organization member chooses a role and enters one or more email addresses.
2. LeadOrbit checks that the inviter can grant the selected role, the address is not already a member, there is no active duplicate invitation, and the plan has an available user seat.
3. A secure invitation token is issued and only its SHA-256 hash is stored in the invitation record.
4. The link expires after seven days.
5. The invitee signs in with the invited email or creates a new account using that email.
6. The server verifies the identity matches the invitation before creating organization membership and assigning the role.
7. The inviter is notified when the invitation is accepted.

Invitations can be listed, resent and revoked. Resending rotates the token and invalidates the prior link. Revoking an invitation invalidates its token. Pending invitations reserve user seats so bulk invitations cannot exceed the plan's user limit. Bulk requests accept up to 50 email addresses and return a per-address result.

**Existing users:** they must sign in with the email address that received the invite. Accepting the invite reuses their existing account and does not change their password.

**New users:** they complete the existing Supabase signup and email-confirmation flow before accepting the invitation.

## 5. Teams

Teams are optional groups inside an organization; an organization can be created without any teams. Examples include Marketing, Sales, Operations and Creative.

- Teams can be created, renamed and deleted within one organization.
- Members can be assigned to and removed from teams.
- A team can have one designated manager.
- A team manager must be an active member of the same organization and is also included in that team's membership.
- Removing a manager from the team clears the manager designation unless another manager is explicitly assigned.
- Server validation rejects users from another organization.
- Team membership and the manager designation do not replace organization roles or permissions. A manager's actions are still governed by their RBAC role.

## 6. Organization profile and deletion

Organization settings include:
- Organization name
- Unique organization slug
- Logo URL
- Business type

Organization deletion is implemented as an Owner-only soft delete with an exact organization-name confirmation. The organization is hidden from member lists and server access is blocked. Pending invitations are revoked and their invite tokens invalidated. Campaigns, leads, integrations and billing history are retained. This is intentionally not a permanent purge.

## 7. Data ownership and isolation

Organization-owned resources must be scoped to their organization. Existing LeadOrbit domain tables and service APIs use organization identifiers to scope access. Every organization-scoped request must validate membership and the required permission server-side.

The new invitation table has RLS enabled and forced. Invite tokens are hashed at rest. The new profile and team-manager migrations extend existing tables instead of creating duplicate organization, member, role or team systems.

## 8. API additions

The PR adds these organization-management endpoints:

| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/api/v1/orgs/{orgId}/profile` | Read organization profile |
| PUT | `/api/v1/orgs/{orgId}/profile` | Update name, slug, logo URL and business type |
| DELETE | `/api/v1/orgs/{orgId}` | Owner-confirmed soft delete |
| GET | `/api/v1/orgs/{orgId}/invitations` | List invitation statuses |
| POST | `/api/v1/orgs/{orgId}/invitations` | Invite one email |
| POST | `/api/v1/orgs/{orgId}/invitations/bulk` | Invite up to 50 emails |
| POST | `/api/v1/orgs/{orgId}/invitations/{invitationId}/resend` | Rotate and resend an invite |
| DELETE | `/api/v1/orgs/{orgId}/invitations/{invitationId}` | Revoke an invite |

The existing RBAC API continues to manage roles, organization members, ownership transfer and teams. Its team API now supports assigning a team manager and validates every assigned member against the organization.

## 9. Database changes in this PR

- `20261226120000_lo_auth_gaps.sql`: `lo_orgs.mfa_policy` and hashed `lo_mfa_recovery_codes` with forced RLS.
- `20261226160000_lo_org_invitation_profile.sql`: organization profile and soft-delete fields; first-class invitation table, status, expiry, unique active-invitation constraint, forced RLS, and soft-delete awareness in `lo_is_organization_member` / `lo_is_organization_owner`.
- `20261226170000_lo_team_manager.sql`: optional organization-scoped team manager field and index.
- Local H2 bootstrap schema (`backend/src/main/resources/schema-rbac.sql`) is extended for the same fields so backend tests exercise the new behavior.

The migration files are committed to the PR and have **not** been applied to staging or production.

## 10. Implementation and verification status

The PR builds on the existing implementation rather than replacing it:
- Existing: global authentication (Supabase Auth), organization creation and memberships, organization switching, RBAC roles/permissions, custom roles, teams CRUD/member assignment, ownership transfer and last-Owner protection.
- Added and hardened in this PR: MFA recovery codes, org/Super-Admin MFA policy enforcement, password change, session revocation, login activity, Google OAuth provider gating, organization profile editing, invitation history/lifecycle, secure invitation acceptance for existing and new users, bulk invites (up to 50), inviter notification, plan-seat accounting for pending invites and expired-invite resends, legacy `/members` invite hardening, Owner-only soft delete, last-owner deactivation protection, ownership transfer atomicity/validation, and org-scoped team manager assignment with automatic cleanup on member removal/deactivation.
- Automated verification: backend `mvn test` suite and frontend TypeScript check, lint, Vitest suite, and production `npm run build` have been executed on this branch. No staging or production migration, deployment, or release is implied by opening this PR.
