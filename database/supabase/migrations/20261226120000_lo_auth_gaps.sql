-- Incremental auth hardening on the existing Supabase Auth + lo_users link.
-- Forward-only. Does not move membership off lo_users.id.
-- Do not apply to staging or production without authorization.

ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS mfa_policy TEXT NOT NULL DEFAULT 'optional';

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'lo_orgs_mfa_policy_chk'
  ) THEN
    ALTER TABLE lo_orgs
      ADD CONSTRAINT lo_orgs_mfa_policy_chk
      CHECK (mfa_policy IN ('optional', 'admins', 'all'));
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS lo_mfa_recovery_codes (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL,
  used_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_mfa_recovery_codes_user_idx
  ON lo_mfa_recovery_codes (user_id)
  WHERE used_at IS NULL;

ALTER TABLE lo_mfa_recovery_codes ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_mfa_recovery_codes FORCE ROW LEVEL SECURITY;
