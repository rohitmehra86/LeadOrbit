# Production security checklist

This RBAC change is not production-ready until the items below are complete.

## Required before production use

- [ ] Apply `20261224120000_lo_rbac.sql` on staging and verify existing owners, admins, managers, and agents can still sign in
- [ ] Confirm staging lead visibility for sales executives matches the assigned-only rule, or remap those members before cutover
- [ ] Confirm existing admins no longer manage billing unless that permission is granted
- [ ] Set `API_AUTH_REQUIRED=true`
- [ ] Set unique `JWT_SECRET` and `TOKEN_ENCRYPTION_KEY`
- [ ] Keep Meta tokens and Google client secrets on the server only
- [ ] Configure Google OAuth only if Google sign-in should be offered
- [ ] Review approval policies for lead export, disconnect, budget edits, role changes, and ownership transfer
- [ ] Confirm support users are absent from customer organizations unless a time-limited grant exists

## Already covered in this branch

- Server permission checks on leads, CRM, campaigns, Meta connect, billing, users, roles, and teams
- Lead field masking and scoped pipeline counts
- MFA enrollment and login challenge
- Session revoke on logout
- Deny-by-default RLS on new RBAC tables
- Forward-only migration that does not drop customer tables

## Out of scope for this change

- Production migration
- Deploy
- Meta ad activation, pause, or publish
- Moving identity to Supabase Auth
