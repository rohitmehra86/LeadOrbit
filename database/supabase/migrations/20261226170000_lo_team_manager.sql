-- Allow an organization-scoped team to designate one manager.
ALTER TABLE lo_teams
  ADD COLUMN IF NOT EXISTS manager_user_id TEXT REFERENCES lo_users(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS lo_teams_manager_idx
  ON lo_teams (org_id, manager_user_id)
  WHERE manager_user_id IS NOT NULL;
