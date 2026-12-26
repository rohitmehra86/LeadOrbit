-- Local H2 / test bootstrap for RBAC. Production uses database/supabase/migrations.

ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS deactivated_at TIMESTAMP;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS last_login_at TIMESTAMP;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS mfa_enabled BOOLEAN DEFAULT FALSE;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS mfa_secret_enc CLOB;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS google_sub VARCHAR(128);
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS auth_user_id VARCHAR(64);

ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS mfa_policy VARCHAR(32) DEFAULT 'optional';
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS slug VARCHAR(80);
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS logo_url VARCHAR(2048);
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS business_type VARCHAR(64);
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP;
ALTER TABLE lo_orgs ADD COLUMN IF NOT EXISTS deleted_by VARCHAR(64);

CREATE TABLE IF NOT EXISTS lo_org_invitations (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  invited_by VARCHAR(64) NOT NULL,
  email VARCHAR(254) NOT NULL,
  role VARCHAR(64) NOT NULL,
  token_hash VARCHAR(64) NOT NULL UNIQUE,
  status VARCHAR(32) NOT NULL DEFAULT 'pending',
  expires_at TIMESTAMP NOT NULL,
  accepted_at TIMESTAMP,
  revoked_at TIMESTAMP,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS lo_org_invitations_org_status_idx
  ON lo_org_invitations (org_id, status, created_at);

ALTER TABLE lo_org_members ADD COLUMN IF NOT EXISTS status VARCHAR(32) DEFAULT 'active';
ALTER TABLE lo_org_members ADD COLUMN IF NOT EXISTS last_login_at TIMESTAMP;

ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS created_by_user_id VARCHAR(64);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS archived_at TIMESTAMP;

ALTER TABLE lo_audit_log ADD COLUMN IF NOT EXISTS resource_type VARCHAR(64);
ALTER TABLE lo_audit_log ADD COLUMN IF NOT EXISTS resource_id VARCHAR(64);

CREATE TABLE IF NOT EXISTS lo_permissions (
  code VARCHAR(128) PRIMARY KEY,
  module VARCHAR(64) NOT NULL,
  label VARCHAR(255) NOT NULL,
  sensitive BOOLEAN NOT NULL DEFAULT FALSE,
  description CLOB
);

CREATE TABLE IF NOT EXISTS lo_roles (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  code VARCHAR(64) NOT NULL,
  name VARCHAR(128) NOT NULL,
  description CLOB,
  system_role BOOLEAN NOT NULL DEFAULT FALSE,
  lead_scope VARCHAR(32) NOT NULL DEFAULT 'ASSIGNED_ONLY',
  ad_account_scope VARCHAR(32) NOT NULL DEFAULT 'ASSIGNED_ONLY',
  analyst_record_access BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  deleted_at TIMESTAMP,
  UNIQUE (org_id, code)
);

CREATE TABLE IF NOT EXISTS lo_role_permissions (
  role_id VARCHAR(64) NOT NULL,
  permission_code VARCHAR(128) NOT NULL,
  PRIMARY KEY (role_id, permission_code)
);

CREATE TABLE IF NOT EXISTS lo_member_roles (
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  role_id VARCHAR(64) NOT NULL,
  PRIMARY KEY (org_id, user_id, role_id)
);

CREATE TABLE IF NOT EXISTS lo_teams (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  name VARCHAR(128) NOT NULL,
  manager_user_id VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  deleted_at TIMESTAMP
);
ALTER TABLE lo_teams ADD COLUMN IF NOT EXISTS manager_user_id VARCHAR(64);

CREATE TABLE IF NOT EXISTS lo_team_members (
  team_id VARCHAR(64) NOT NULL,
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  PRIMARY KEY (team_id, user_id)
);

CREATE TABLE IF NOT EXISTS lo_member_ad_accounts (
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  ad_account_id VARCHAR(64) NOT NULL,
  PRIMARY KEY (org_id, user_id, ad_account_id)
);

CREATE TABLE IF NOT EXISTS lo_approval_policies (
  org_id VARCHAR(64) NOT NULL,
  action VARCHAR(64) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  threshold_value INT,
  PRIMARY KEY (org_id, action)
);

CREATE TABLE IF NOT EXISTS lo_approval_requests (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  requester_id VARCHAR(64) NOT NULL,
  action VARCHAR(64) NOT NULL,
  resource_type VARCHAR(64),
  resource_id VARCHAR(64),
  payload CLOB,
  status VARCHAR(32) NOT NULL DEFAULT 'pending',
  expires_at TIMESTAMP,
  decided_at TIMESTAMP,
  decided_by VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_approval_actions (
  id VARCHAR(64) PRIMARY KEY,
  request_id VARCHAR(64) NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  decision VARCHAR(32) NOT NULL,
  note CLOB,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_platform_support (
  user_id VARCHAR(64) PRIMARY KEY,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_support_access_grants (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  support_user_id VARCHAR(64) NOT NULL,
  granted_by VARCHAR(64) NOT NULL,
  reason CLOB,
  expires_at TIMESTAMP NOT NULL,
  revoked_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_mfa_challenges (
  id VARCHAR(64) PRIMARY KEY,
  user_id VARCHAR(64) NOT NULL,
  expires_at TIMESTAMP NOT NULL,
  consumed_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_mfa_recovery_codes (
  id VARCHAR(64) PRIMARY KEY,
  user_id VARCHAR(64) NOT NULL,
  code_hash VARCHAR(255) NOT NULL,
  used_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_lead_shares (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  lead_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64),
  team_id VARCHAR(64),
  shared_by VARCHAR(64) NOT NULL,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS lo_lead_shares_lead_idx ON lo_lead_shares (org_id, lead_id);
CREATE INDEX IF NOT EXISTS lo_lead_shares_user_idx ON lo_lead_shares (org_id, user_id);
CREATE INDEX IF NOT EXISTS lo_lead_shares_team_idx ON lo_lead_shares (org_id, team_id);
