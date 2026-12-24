-- Explicit lead sharing for the EXPLICITLY_SHARED data scope.
-- Forward-only. Does not edit 20261224120000_lo_rbac.sql.
-- Apply on staging/local first. Do not apply to production without authorization.

CREATE TABLE IF NOT EXISTS lo_lead_shares (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  lead_id TEXT NOT NULL REFERENCES lo_leads(id) ON DELETE CASCADE,
  user_id TEXT REFERENCES lo_users(id) ON DELETE CASCADE,
  team_id TEXT REFERENCES lo_teams(id) ON DELETE CASCADE,
  shared_by TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT lo_lead_shares_target_chk CHECK (
    (user_id IS NOT NULL AND team_id IS NULL)
    OR (user_id IS NULL AND team_id IS NOT NULL)
  )
);

CREATE UNIQUE INDEX IF NOT EXISTS lo_lead_shares_user_uidx
  ON lo_lead_shares (org_id, lead_id, user_id)
  WHERE user_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS lo_lead_shares_team_uidx
  ON lo_lead_shares (org_id, lead_id, team_id)
  WHERE team_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS lo_lead_shares_lead_idx
  ON lo_lead_shares (org_id, lead_id);

CREATE INDEX IF NOT EXISTS lo_lead_shares_user_idx
  ON lo_lead_shares (org_id, user_id);

CREATE INDEX IF NOT EXISTS lo_lead_shares_team_idx
  ON lo_lead_shares (org_id, team_id);

CREATE OR REPLACE FUNCTION lo_lead_shared_with(p_org_id TEXT, p_user_id TEXT, p_lead_id TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM lo_lead_shares s
    WHERE s.org_id = p_org_id
      AND s.lead_id = p_lead_id
      AND (
        s.user_id = p_user_id
        OR EXISTS (
          SELECT 1 FROM lo_team_members tm
          WHERE tm.org_id = p_org_id
            AND tm.user_id = p_user_id
            AND tm.team_id = s.team_id
        )
      )
  );
$$;

CREATE OR REPLACE FUNCTION lo_can_access_lead(p_org_id TEXT, p_user_id TEXT, p_lead_id TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_assigned TEXT;
  v_created TEXT;
  v_scope TEXT;
BEGIN
  IF NOT lo_has_permission(p_org_id, p_user_id, 'leads.view') THEN
    RETURN FALSE;
  END IF;
  SELECT assigned_user_id, created_by_user_id
    INTO v_assigned, v_created
  FROM lo_leads
  WHERE id = p_lead_id AND org_id = p_org_id;
  IF NOT FOUND THEN
    RETURN FALSE;
  END IF;
  IF lo_has_permission(p_org_id, p_user_id, 'leads.view_all') THEN
    RETURN TRUE;
  END IF;
  SELECT r.lead_scope INTO v_scope
  FROM lo_member_roles mr
  JOIN lo_roles r ON r.id = mr.role_id
  WHERE mr.org_id = p_org_id AND mr.user_id = p_user_id
  LIMIT 1;
  IF v_scope = 'ALL_ORGANIZATION' THEN
    RETURN TRUE;
  END IF;
  IF lo_lead_shared_with(p_org_id, p_user_id, p_lead_id) THEN
    RETURN TRUE;
  END IF;
  IF v_scope = 'EXPLICITLY_SHARED' THEN
    RETURN FALSE;
  END IF;
  IF v_scope = 'ASSIGNED_TEAM' THEN
    RETURN v_assigned = p_user_id OR EXISTS (
      SELECT 1
      FROM lo_team_members me
      JOIN lo_team_members them ON them.team_id = me.team_id
      WHERE me.org_id = p_org_id AND me.user_id = p_user_id AND them.user_id = v_assigned
    );
  END IF;
  IF v_scope = 'CREATED_BY_ME' THEN
    RETURN v_created = p_user_id;
  END IF;
  RETURN v_assigned = p_user_id;
END;
$$;

REVOKE ALL ON FUNCTION lo_lead_shared_with(TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_can_access_lead(TEXT, TEXT, TEXT) FROM PUBLIC;

ALTER TABLE lo_lead_shares ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_lead_shares FORCE ROW LEVEL SECURITY;

-- Deny-by-default for PostgREST. The Java API uses the database owner/service connection.
