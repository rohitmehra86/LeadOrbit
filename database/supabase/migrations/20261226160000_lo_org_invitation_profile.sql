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
CREATE UNIQUE INDEX IF NOT EXISTS lo_org_invitations_active_email_uidx
  ON lo_org_invitations (org_id, lower(email))
  WHERE status = 'pending';

ALTER TABLE lo_org_invitations ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_org_invitations FORCE ROW LEVEL SECURITY;
