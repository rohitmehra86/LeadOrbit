-- LeadOrbit organization profile and first-class invitation lifecycle.
-- Forward-only; existing tenants, auth links and RBAC records are preserved.

ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS slug TEXT;
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS logo_url TEXT;
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS business_type TEXT;
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS deleted_by TEXT;

DROP INDEX IF EXISTS lo_orgs_slug_uidx;
CREATE UNIQUE INDEX IF NOT EXISTS lo_orgs_slug_uidx
  ON lo_orgs (lower(slug))
  WHERE slug IS NOT NULL AND slug <> '' AND deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS lo_org_invitations (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  invited_by TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  email TEXT NOT NULL,
  role TEXT NOT NULL,
  token_hash TEXT NOT NULL UNIQUE,
  status TEXT NOT NULL DEFAULT 'pending'
    CHECK (status IN ('pending','accepted','revoked','expired')),
  expires_at TIMESTAMPTZ NOT NULL,
  accepted_at TIMESTAMPTZ,
  revoked_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_org_invitations_org_status_idx
  ON lo_org_invitations (org_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS lo_org_invitations_invited_by_idx
  ON lo_org_invitations (invited_by);
CREATE UNIQUE INDEX IF NOT EXISTS lo_org_invitations_active_email_uidx
  ON lo_org_invitations (org_id, lower(email))
  WHERE status = 'pending';

ALTER TABLE lo_org_invitations ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_org_invitations FORCE ROW LEVEL SECURITY;

-- Keep RBAC SQL helpers aligned with organization soft deletion.
CREATE OR REPLACE FUNCTION lo_is_organization_member(p_org_id TEXT, p_user_id TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM lo_org_members m
    JOIN lo_orgs o ON o.id = m.org_id
    WHERE m.org_id = p_org_id
      AND m.user_id = p_user_id
      AND o.deleted_at IS NULL
      AND COALESCE(m.status, 'active') = 'active'
  );
$$;

CREATE OR REPLACE FUNCTION lo_is_organization_owner(p_org_id TEXT, p_user_id TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM lo_member_roles mr
    JOIN lo_roles r ON r.id = mr.role_id
    JOIN lo_org_members m ON m.org_id = mr.org_id AND m.user_id = mr.user_id
    JOIN lo_orgs o ON o.id = mr.org_id
    WHERE mr.org_id = p_org_id
      AND mr.user_id = p_user_id
      AND r.code = 'organization_owner'
      AND r.deleted_at IS NULL
      AND o.deleted_at IS NULL
      AND COALESCE(m.status, 'active') = 'active'
  ) OR EXISTS (
    SELECT 1
    FROM lo_org_members m
    JOIN lo_orgs o ON o.id = m.org_id
    WHERE m.org_id = p_org_id
      AND m.user_id = p_user_id
      AND lower(m.role) = 'owner'
      AND o.deleted_at IS NULL
      AND COALESCE(m.status, 'active') = 'active'
  );
$$;

CREATE OR REPLACE FUNCTION lo_has_permission(p_org_id TEXT, p_user_id TEXT, p_permission TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT lo_is_organization_owner(p_org_id, p_user_id)
  OR EXISTS (
    SELECT 1
    FROM lo_member_roles mr
    JOIN lo_roles r ON r.id = mr.role_id
    JOIN lo_role_permissions rp ON rp.role_id = mr.role_id
    JOIN lo_org_members m ON m.org_id = mr.org_id AND m.user_id = mr.user_id
    JOIN lo_orgs o ON o.id = mr.org_id
    WHERE mr.org_id = p_org_id
      AND mr.user_id = p_user_id
      AND rp.permission_code = p_permission
      AND r.deleted_at IS NULL
      AND o.deleted_at IS NULL
      AND COALESCE(m.status, 'active') = 'active'
  );
$$;

REVOKE ALL ON FUNCTION lo_is_organization_member(TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_is_organization_owner(TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_has_permission(TEXT, TEXT, TEXT) FROM PUBLIC;
