# Authentication and authorization

When `SUPABASE_URL` and `SUPABASE_ANON_KEY` are set, Supabase Auth is the identity provider for login, signup, email verification, password reset, Google sign-in, MFA, logout, session expiry, and session revocation. LeadOrbit still stores organization membership on `lo_users.id`. `lo_users.auth_user_id` links that profile to `auth.users.id`. There is no second application auth table.

Existing users keep their organization because a matching email links to the existing `lo_users` row. `SUPABASE_SERVICE_ROLE_KEY` is required so the first successful password check can import the existing BCrypt hash into Supabase Auth. Deactivated accounts are not imported.

When those Supabase keys are absent, local development and automated tests keep the previous LeadOrbit JWT login.

## Sign-in surfaces

- `/login`, `/signup`, `/register`
- `/forgot-password`, `/reset-password`, `/verify-email`
- `/auth/callback`, `/mfa`, `/unauthorized`

When Supabase Auth is configured, the browser signs in with Supabase and sends the access token to the API. The API verifies that token with the Supabase Auth server, then maps it to the existing `lo_users` row. MFA-protected accounts must complete TOTP before the API accepts the session. A recovery code can be used on `/mfa` if the authenticator is unavailable. Logout signs out the current Supabase session. `/api/v1/auth/sessions/revoke-all` signs out every Supabase session for that user.

When Supabase Auth is not configured, passwords stay on `lo_users` with BCrypt and login returns a LeadOrbit JWT. MFA then uses a short-lived challenge. Logout revokes the current `jti`.

Google sign-in is offered only when the Supabase Google provider is enabled, or when the legacy Google client id and secret are set and Supabase Auth is off. `/api/v1/auth/providers` reports that flag. Redirects after login are limited to same-origin relative paths.

Deactivated accounts cannot sign in. Deactivated memberships cannot call org APIs.

## Password, recovery, and policy

Signed-in users change password at `/api/v1/auth/password/change` after confirming the current password. Other sessions are revoked. Password reset revokes every session.

MFA recovery codes are generated when TOTP is confirmed. They are stored as BCrypt hashes, shown once, and consumed on use. Supabase TOTP remains the authenticator factor. A successful recovery resets the lost factor so the user can enroll again.

Organization MFA policy is `optional`, `admins`, or `all`. Owners and security managers set it at `/api/v1/orgs/{orgId}/security/mfa-policy`. Platform support users, treated as Super Admin, must enroll MFA. The API enforces enrollment on org data routes. Frontend role checks are not trusted.

Successful Supabase session link writes `auth.login`, updates `last_login_at`, and sets `lo_users.email_verified` from Auth confirmation for that linked row only.

## Authorization

`AuthorizationService` is the application source of truth. Controllers ask for a permission code such as `leads.export`. They do not decide access from a role name.

Each request checks:

1. Authenticated user
2. Active organization membership
3. MFA enrollment when policy requires it
4. Permission
5. Data scope for the resource
6. Field-level presentation for lead phone, email, and name

Frontend permission checks only hide navigation and buttons.

## Platform support and organization owner

Platform support users are listed in `lo_platform_support`. They have no customer data access until an organization owner or security manager grants a time-limited `lo_support_access_grants` row. Support access is audited. These Super Admin accounts must use MFA.

The organization owner administers one customer organization. Owner is not a platform role.

## Configuration

- `API_AUTH_REQUIRED=true` in production
- `JWT_SECRET` unique and strong
- `TOKEN_ENCRYPTION_KEY` for MFA secrets and Meta tokens
- Optional Google OAuth variables above
- `SUPABASE_URL`, `SUPABASE_ANON_KEY`, and `SUPABASE_SERVICE_ROLE_KEY` for Supabase Auth
- `NEXT_PUBLIC_SUPABASE_URL` and `NEXT_PUBLIC_SUPABASE_ANON_KEY` are optional because the browser reads the publishable Auth config from `/api/v1/auth/providers`
- Supabase Auth redirect URLs must include `/auth/callback`, `/reset-password`, and `/verify-email`
- Enable the Google provider in the Supabase project before Google sign-in can work
- Apply `database/supabase/migrations/20261224120000_lo_rbac.sql`, `20261224153000_lo_lead_shares.sql`, `20261224180000_lo_auth_user_link.sql`, `20261226120000_lo_auth_gaps.sql`, `20261226160000_lo_org_invitation_profile.sql`, and `20261226170000_lo_team_manager.sql` in filename order on staging before production
