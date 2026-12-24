# Authentication and authorization

When `SUPABASE_URL` and `SUPABASE_ANON_KEY` are set, Supabase Auth is the identity provider for login, signup, email verification, password reset, Google sign-in, MFA, logout, session expiry, and session revocation. LeadOrbit still stores organization membership on `lo_users.id`. `lo_users.auth_user_id` links that profile to `auth.users.id`. There is no second application auth table.

Existing users keep their organization because a matching email links to the existing `lo_users` row. Before cutover, `SUPABASE_SERVICE_ROLE_KEY` is required so the first successful password check can import the existing BCrypt hash into Supabase Auth. That backfill is not run against staging or production in this change.

When those Supabase keys are absent, local development and automated tests keep the previous LeadOrbit JWT login.

## Sign-in surfaces

- `/login`, `/signup`, `/register`
- `/forgot-password`, `/reset-password`, `/verify-email`
- `/auth/callback`, `/mfa`, `/unauthorized`

When Supabase Auth is configured, the browser signs in with Supabase and sends the access token to the API. The API verifies that token with the Supabase Auth server, then maps it to the existing `lo_users` row. MFA-protected accounts must complete TOTP before the API accepts the session. Logout signs out the current Supabase session. `/api/v1/auth/sessions/revoke-all` signs out every Supabase session for that user.

When Supabase Auth is not configured, passwords stay on `lo_users` with BCrypt and login returns a LeadOrbit JWT. MFA then uses a short-lived challenge. Logout revokes the current `jti`.

Google sign-in uses the Supabase Google provider when Supabase Auth is configured. Otherwise it is available only when `GOOGLE_OAUTH_CLIENT_ID`, `GOOGLE_OAUTH_CLIENT_SECRET`, and `GOOGLE_OAUTH_REDIRECT_URI` are set. Redirects after login are limited to same-origin relative paths.

Deactivated accounts cannot sign in. Deactivated memberships cannot call org APIs.

## Authorization

`AuthorizationService` is the application source of truth. Controllers ask for a permission code such as `leads.export`. They do not decide access from a role name.

Each request checks:

1. Authenticated user
2. Active organization membership
3. Permission
4. Data scope for the resource
5. Field-level presentation for lead phone, email, and name

Frontend permission checks only hide navigation and buttons.

## Platform support and organization owner

Platform support users are listed in `lo_platform_support`. They have no customer data access until an organization owner or security manager grants a time-limited `lo_support_access_grants` row. Support access is audited.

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
- Apply `database/supabase/migrations/20261224120000_lo_rbac.sql`, `20261224153000_lo_lead_shares.sql`, and `20261224180000_lo_auth_user_link.sql` on staging before production
