-- Link existing LeadOrbit users to Supabase Auth without moving organization membership.
-- Forward-only. Do not apply to staging or production without authorization.
-- lo_users.id stays the membership key in lo_org_members. auth_user_id stores auth.users.id.

ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS auth_user_id TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS lo_users_auth_user_id_uidx
  ON lo_users (auth_user_id)
  WHERE auth_user_id IS NOT NULL;
