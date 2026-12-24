# Authentication and authorization

LeadOrbit keeps its existing identity model. Users sign in with email and password against `lo_users`. The API issues a JWT. This work does not migrate production identity to Supabase Auth.

## Sign-in surfaces

- `/login`, `/signup`, `/register`
- `/forgot-password`, `/reset-password`, `/verify-email`
- `/auth/callback`, `/mfa`, `/unauthorized`

Passwords are stored with BCrypt. Login returns a JWT unless MFA is enabled, in which case the API returns a short-lived challenge and the session is issued only after TOTP verification. Logout revokes the current `jti`. `/api/v1/auth/sessions/revoke-all` revokes every session for the signed-in user.

Google sign-in is available only when `GOOGLE_OAUTH_CLIENT_ID`, `GOOGLE_OAUTH_CLIENT_SECRET`, and `GOOGLE_OAUTH_REDIRECT_URI` are set. Redirects after login are limited to same-origin relative paths.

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
- Apply `database/supabase/migrations/20261224120000_lo_rbac.sql` on staging before production
