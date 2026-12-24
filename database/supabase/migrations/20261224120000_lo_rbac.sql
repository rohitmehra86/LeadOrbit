-- LeadOrbit RBAC, data scopes, approvals, support access, and auth hardening.
-- Forward-only. Does not drop existing tables or rewrite historical migrations.
-- Apply on staging/local first. Do not apply to production without authorization.

ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS deactivated_at TIMESTAMPTZ;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS last_login_at TIMESTAMPTZ;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS mfa_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS mfa_secret_enc TEXT;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS google_sub TEXT;

ALTER TABLE lo_org_members ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'active';
ALTER TABLE lo_org_members ADD COLUMN IF NOT EXISTS last_login_at TIMESTAMPTZ;

ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS created_by_user_id TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ;

ALTER TABLE lo_audit_log ADD COLUMN IF NOT EXISTS resource_type TEXT;
ALTER TABLE lo_audit_log ADD COLUMN IF NOT EXISTS resource_id TEXT;
ALTER TABLE lo_audit_log ADD COLUMN IF NOT EXISTS metadata TEXT;

CREATE TABLE IF NOT EXISTS lo_permissions (
  code TEXT PRIMARY KEY,
  module TEXT NOT NULL,
  label TEXT NOT NULL,
  sensitive BOOLEAN NOT NULL DEFAULT FALSE,
  description TEXT
);

CREATE TABLE IF NOT EXISTS lo_roles (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  description TEXT,
  system_role BOOLEAN NOT NULL DEFAULT FALSE,
  lead_scope TEXT NOT NULL DEFAULT 'ASSIGNED_ONLY',
  ad_account_scope TEXT NOT NULL DEFAULT 'ASSIGNED_ONLY',
  analyst_record_access BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ,
  UNIQUE (org_id, code)
);

CREATE INDEX IF NOT EXISTS lo_roles_org_idx ON lo_roles (org_id);

CREATE TABLE IF NOT EXISTS lo_role_permissions (
  role_id TEXT NOT NULL REFERENCES lo_roles(id) ON DELETE CASCADE,
  permission_code TEXT NOT NULL REFERENCES lo_permissions(code) ON DELETE CASCADE,
  PRIMARY KEY (role_id, permission_code)
);

CREATE TABLE IF NOT EXISTS lo_member_roles (
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  role_id TEXT NOT NULL REFERENCES lo_roles(id) ON DELETE CASCADE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, user_id, role_id)
);

CREATE INDEX IF NOT EXISTS lo_member_roles_user_idx ON lo_member_roles (user_id);

CREATE TABLE IF NOT EXISTS lo_teams (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS lo_teams_org_idx ON lo_teams (org_id);

CREATE TABLE IF NOT EXISTS lo_team_members (
  team_id TEXT NOT NULL REFERENCES lo_teams(id) ON DELETE CASCADE,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (team_id, user_id)
);

CREATE INDEX IF NOT EXISTS lo_team_members_user_idx ON lo_team_members (org_id, user_id);

CREATE TABLE IF NOT EXISTS lo_member_ad_accounts (
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  ad_account_id TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, user_id, ad_account_id)
);

CREATE TABLE IF NOT EXISTS lo_approval_policies (
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  action TEXT NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  threshold_value INT,
  PRIMARY KEY (org_id, action)
);

CREATE TABLE IF NOT EXISTS lo_approval_requests (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  requester_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  action TEXT NOT NULL,
  resource_type TEXT,
  resource_id TEXT,
  payload TEXT,
  status TEXT NOT NULL DEFAULT 'pending',
  expires_at TIMESTAMPTZ,
  decided_at TIMESTAMPTZ,
  decided_by TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_approval_requests_org_idx
  ON lo_approval_requests (org_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS lo_approval_actions (
  id TEXT PRIMARY KEY,
  request_id TEXT NOT NULL REFERENCES lo_approval_requests(id) ON DELETE CASCADE,
  actor_id TEXT NOT NULL,
  decision TEXT NOT NULL,
  note TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS lo_platform_support (
  user_id TEXT PRIMARY KEY REFERENCES lo_users(id) ON DELETE CASCADE,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS lo_support_access_grants (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  support_user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  granted_by TEXT NOT NULL,
  reason TEXT,
  expires_at TIMESTAMPTZ NOT NULL,
  revoked_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_support_access_active_idx
  ON lo_support_access_grants (org_id, support_user_id, expires_at);

CREATE TABLE IF NOT EXISTS lo_mfa_challenges (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  expires_at TIMESTAMPTZ NOT NULL,
  consumed_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO lo_permissions (code, module, label, sensitive, description) VALUES
  ('organization.view', 'organization', 'View organization', FALSE, 'View organization'),
  ('organization.settings.manage', 'organization', 'Manage organization settings', FALSE, 'Manage organization settings'),
  ('organization.security.manage', 'organization', 'Manage security settings', TRUE, 'Manage security settings'),
  ('organization.transfer_ownership', 'organization', 'Transfer ownership', TRUE, 'Transfer ownership'),
  ('organization.delete', 'organization', 'Delete organization', TRUE, 'Delete organization'),
  ('users.view', 'users', 'View users', FALSE, 'View users'),
  ('users.invite', 'users', 'Invite users', FALSE, 'Invite users'),
  ('users.edit', 'users', 'Edit users', FALSE, 'Edit users'),
  ('users.deactivate', 'users', 'Deactivate users', TRUE, 'Deactivate users'),
  ('users.reactivate', 'users', 'Reactivate users', FALSE, 'Reactivate users'),
  ('users.remove', 'users', 'Remove membership', TRUE, 'Remove membership'),
  ('users.assign_roles', 'users', 'Assign roles', TRUE, 'Assign roles'),
  ('teams.view', 'teams', 'View teams', FALSE, 'View teams'),
  ('teams.create', 'teams', 'Create teams', FALSE, 'Create teams'),
  ('teams.edit', 'teams', 'Edit teams', FALSE, 'Edit teams'),
  ('teams.delete', 'teams', 'Delete teams', TRUE, 'Delete teams'),
  ('teams.assign_members', 'teams', 'Assign team members', FALSE, 'Assign team members'),
  ('roles.view', 'roles', 'View roles', FALSE, 'View roles'),
  ('roles.create', 'roles', 'Create roles', TRUE, 'Create roles'),
  ('roles.edit', 'roles', 'Edit roles', TRUE, 'Edit roles'),
  ('roles.delete', 'roles', 'Delete roles', TRUE, 'Delete roles'),
  ('permissions.view', 'roles', 'View permissions', FALSE, 'View permissions'),
  ('permissions.manage', 'roles', 'Manage permissions', TRUE, 'Manage permissions'),
  ('ads.view', 'ads', 'View ads', FALSE, 'View ads'),
  ('ads.create', 'ads', 'Create ads', FALSE, 'Create ads'),
  ('ads.edit', 'ads', 'Edit ads', FALSE, 'Edit ads'),
  ('ads.delete', 'ads', 'Delete ads', TRUE, 'Delete ads'),
  ('ads.publish', 'ads', 'Publish ads', TRUE, 'Publish ads'),
  ('ads.pause', 'ads', 'Pause ads', FALSE, 'Pause ads'),
  ('ads.duplicate', 'ads', 'Duplicate ads', FALSE, 'Duplicate ads'),
  ('ads.manage_budget', 'ads', 'Manage advertising budgets', TRUE, 'Manage advertising budgets'),
  ('ads.manage_creatives', 'ads', 'Manage creatives', FALSE, 'Manage creatives'),
  ('ads.view_analytics', 'ads', 'View campaign analytics', FALSE, 'View campaign analytics'),
  ('ads.export_reports', 'ads', 'Export campaign reports', TRUE, 'Export campaign reports'),
  ('ad_accounts.view', 'ads', 'View advertising accounts', FALSE, 'View advertising accounts'),
  ('ad_accounts.assign', 'ads', 'Assign advertising accounts', TRUE, 'Assign advertising accounts'),
  ('ad_accounts.manage', 'ads', 'Manage advertising accounts', TRUE, 'Manage advertising accounts'),
  ('ad_accounts.connect', 'ads', 'Connect advertising accounts', TRUE, 'Connect advertising accounts'),
  ('ad_accounts.disconnect', 'ads', 'Disconnect advertising accounts', TRUE, 'Disconnect advertising accounts'),
  ('integrations.view', 'integrations', 'View integrations', FALSE, 'View integrations'),
  ('integrations.manage', 'integrations', 'Manage integrations', TRUE, 'Manage integrations'),
  ('integrations.reauthorize', 'integrations', 'Reauthorize integrations', TRUE, 'Reauthorize integrations'),
  ('leads.view', 'leads', 'View leads', FALSE, 'View leads'),
  ('leads.view_all', 'leads', 'View all organization leads', FALSE, 'View all organization leads'),
  ('leads.view_assigned', 'leads', 'View assigned leads', FALSE, 'View assigned leads'),
  ('leads.view_team', 'leads', 'View team leads', FALSE, 'View team leads'),
  ('leads.view_created', 'leads', 'View leads created by me', FALSE, 'View leads created by me'),
  ('leads.create', 'leads', 'Create leads', FALSE, 'Create leads'),
  ('leads.edit', 'leads', 'Edit leads', FALSE, 'Edit leads'),
  ('leads.delete', 'leads', 'Delete leads', TRUE, 'Delete leads'),
  ('leads.archive', 'leads', 'Archive leads', TRUE, 'Archive leads'),
  ('leads.restore', 'leads', 'Restore leads', FALSE, 'Restore leads'),
  ('leads.assign', 'leads', 'Assign leads', FALSE, 'Assign leads'),
  ('leads.reassign', 'leads', 'Reassign leads', FALSE, 'Reassign leads'),
  ('leads.bulk_assign', 'leads', 'Bulk assign leads', TRUE, 'Bulk assign leads'),
  ('leads.import', 'leads', 'Import leads', TRUE, 'Import leads'),
  ('leads.export', 'leads', 'Export leads', TRUE, 'Export leads'),
  ('leads.merge', 'leads', 'Merge leads', TRUE, 'Merge leads'),
  ('leads.deduplicate', 'leads', 'Deduplicate leads', TRUE, 'Deduplicate leads'),
  ('leads.bulk_update', 'leads', 'Bulk update leads', TRUE, 'Bulk update leads'),
  ('leads.manage_sources', 'leads', 'Manage lead sources', FALSE, 'Manage lead sources'),
  ('leads.manage_pipeline', 'leads', 'Manage lead pipelines', FALSE, 'Manage lead pipelines'),
  ('leads.manage_statuses', 'leads', 'Manage lead statuses', FALSE, 'Manage lead statuses'),
  ('leads.view_activity', 'leads', 'View lead activity', FALSE, 'View lead activity'),
  ('leads.view_phone', 'privacy', 'View lead phone numbers', FALSE, 'View lead phone numbers'),
  ('leads.view_email', 'privacy', 'View lead email addresses', FALSE, 'View lead email addresses'),
  ('leads.view_personal_details', 'privacy', 'View personal lead details', FALSE, 'View personal lead details'),
  ('leads.view_budget', 'privacy', 'View lead budget', FALSE, 'View lead budget'),
  ('leads.view_customer_conversations', 'privacy', 'View customer conversations', FALSE, 'View customer conversations'),
  ('leads.edit_sensitive_fields', 'privacy', 'Edit sensitive lead fields', TRUE, 'Edit sensitive lead fields'),
  ('leads.mask_sensitive_fields', 'privacy', 'Mask sensitive lead fields', FALSE, 'Mask sensitive lead fields'),
  ('followups.view', 'sales', 'View follow-ups', FALSE, 'View follow-ups'),
  ('followups.create', 'sales', 'Create follow-ups', FALSE, 'Create follow-ups'),
  ('followups.edit', 'sales', 'Edit follow-ups', FALSE, 'Edit follow-ups'),
  ('followups.delete', 'sales', 'Delete follow-ups', FALSE, 'Delete follow-ups'),
  ('calls.log', 'sales', 'Log calls', FALSE, 'Log calls'),
  ('calls.view', 'sales', 'View calls', FALSE, 'View calls'),
  ('calls.recording.view', 'sales', 'View call recordings', TRUE, 'View call recordings'),
  ('leads.add_notes', 'sales', 'Add lead notes', FALSE, 'Add lead notes'),
  ('leads.update_status', 'sales', 'Update lead status', FALSE, 'Update lead status'),
  ('leads.update_conversion', 'sales', 'Update conversion details', FALSE, 'Update conversion details'),
  ('site_visits.view', 'sales', 'View site visits', FALSE, 'View site visits'),
  ('site_visits.create', 'sales', 'Schedule site visits', FALSE, 'Schedule site visits'),
  ('site_visits.edit', 'sales', 'Edit site visits', FALSE, 'Edit site visits'),
  ('site_visits.cancel', 'sales', 'Cancel site visits', FALSE, 'Cancel site visits'),
  ('sales_targets.view', 'sales', 'View sales targets', FALSE, 'View sales targets'),
  ('sales_targets.manage', 'sales', 'Manage sales targets', FALSE, 'Manage sales targets'),
  ('sales_performance.view_personal', 'sales', 'View personal performance', FALSE, 'View personal performance'),
  ('sales_performance.view_team', 'sales', 'View team performance', FALSE, 'View team performance'),
  ('sales_performance.view_all', 'sales', 'View organization performance', FALSE, 'View organization performance'),
  ('whatsapp.view', 'whatsapp', 'View WhatsApp', FALSE, 'View WhatsApp'),
  ('whatsapp.connect', 'whatsapp', 'Connect WhatsApp', TRUE, 'Connect WhatsApp'),
  ('whatsapp.manage_templates', 'whatsapp', 'Manage WhatsApp templates', FALSE, 'Manage WhatsApp templates'),
  ('whatsapp.send_messages', 'whatsapp', 'Send WhatsApp messages', FALSE, 'Send WhatsApp messages'),
  ('whatsapp.manage_campaigns', 'whatsapp', 'Manage WhatsApp campaigns', TRUE, 'Manage WhatsApp campaigns'),
  ('whatsapp.view_conversations', 'whatsapp', 'View WhatsApp conversations', FALSE, 'View WhatsApp conversations'),
  ('whatsapp.export_conversations', 'whatsapp', 'Export WhatsApp conversations', TRUE, 'Export WhatsApp conversations'),
  ('analytics.view', 'analytics', 'View analytics', FALSE, 'View analytics'),
  ('analytics.campaign.view', 'analytics', 'View campaign analytics', FALSE, 'View campaign analytics'),
  ('analytics.team.view', 'analytics', 'View team analytics', FALSE, 'View team analytics'),
  ('analytics.personal.view', 'analytics', 'View personal dashboard', FALSE, 'View personal dashboard'),
  ('analytics.organization.view', 'analytics', 'View organization analytics', FALSE, 'View organization analytics'),
  ('analytics.export', 'analytics', 'Export analytics', TRUE, 'Export analytics'),
  ('reports.view', 'analytics', 'View reports', FALSE, 'View reports'),
  ('reports.create', 'analytics', 'Create reports', FALSE, 'Create reports'),
  ('reports.export', 'analytics', 'Export reports', TRUE, 'Export reports'),
  ('billing.view', 'billing', 'View billing', FALSE, 'View billing'),
  ('billing.manage', 'billing', 'Manage billing', TRUE, 'Manage billing'),
  ('billing.change_plan', 'billing', 'Change plan', TRUE, 'Change plan'),
  ('billing.manage_payment_methods', 'billing', 'Manage payment methods', TRUE, 'Manage payment methods'),
  ('billing.view_invoices', 'billing', 'View invoices', FALSE, 'View invoices'),
  ('billing.manage_invoices', 'billing', 'Manage invoices', TRUE, 'Manage invoices')
ON CONFLICT (code) DO NOTHING;

CREATE OR REPLACE FUNCTION lo_is_organization_member(p_org_id TEXT, p_user_id TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1 FROM lo_org_members
    WHERE org_id = p_org_id
      AND user_id = p_user_id
      AND COALESCE(status, 'active') = 'active'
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
    WHERE mr.org_id = p_org_id
      AND mr.user_id = p_user_id
      AND r.code = 'organization_owner'
      AND r.deleted_at IS NULL
  ) OR EXISTS (
    SELECT 1 FROM lo_org_members
    WHERE org_id = p_org_id AND user_id = p_user_id AND lower(role) = 'owner'
      AND COALESCE(status, 'active') = 'active'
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
    JOIN lo_role_permissions rp ON rp.role_id = mr.role_id
    JOIN lo_org_members m ON m.org_id = mr.org_id AND m.user_id = mr.user_id
    WHERE mr.org_id = p_org_id
      AND mr.user_id = p_user_id
      AND rp.permission_code = p_permission
      AND COALESCE(m.status, 'active') = 'active'
  );
$$;

CREATE OR REPLACE FUNCTION lo_is_team_member(p_org_id TEXT, p_user_id TEXT, p_team_id TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1 FROM lo_team_members
    WHERE org_id = p_org_id AND user_id = p_user_id AND team_id = p_team_id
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
  v_scope TEXT;
BEGIN
  IF NOT lo_has_permission(p_org_id, p_user_id, 'leads.view') THEN
    RETURN FALSE;
  END IF;
  SELECT assigned_user_id INTO v_assigned FROM lo_leads WHERE id = p_lead_id AND org_id = p_org_id;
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
  IF v_scope = 'ASSIGNED_TEAM' THEN
    RETURN v_assigned = p_user_id OR EXISTS (
      SELECT 1
      FROM lo_team_members me
      JOIN lo_team_members them ON them.team_id = me.team_id
      WHERE me.org_id = p_org_id AND me.user_id = p_user_id AND them.user_id = v_assigned
    );
  END IF;
  RETURN v_assigned = p_user_id;
END;
$$;

CREATE OR REPLACE FUNCTION lo_can_access_ad_account(p_org_id TEXT, p_user_id TEXT, p_ad_account_id TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT lo_has_permission(p_org_id, p_user_id, 'ads.view')
    AND (
      lo_is_organization_owner(p_org_id, p_user_id)
      OR EXISTS (
        SELECT 1 FROM lo_member_roles mr
        JOIN lo_roles r ON r.id = mr.role_id
        WHERE mr.org_id = p_org_id AND mr.user_id = p_user_id
          AND r.ad_account_scope = 'ALL_ORGANIZATION'
      )
      OR EXISTS (
        SELECT 1 FROM lo_member_ad_accounts
        WHERE org_id = p_org_id AND user_id = p_user_id
          AND (ad_account_id = p_ad_account_id OR ad_account_id = 'act_' || p_ad_account_id)
      )
    );
$$;

REVOKE ALL ON FUNCTION lo_is_organization_member(TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_is_organization_owner(TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_has_permission(TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_is_team_member(TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_can_access_lead(TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION lo_can_access_ad_account(TEXT, TEXT, TEXT) FROM PUBLIC;

DO $$
DECLARE t TEXT;
BEGIN
  FOREACH t IN ARRAY ARRAY[
    'lo_permissions','lo_roles','lo_role_permissions','lo_member_roles','lo_teams',
    'lo_team_members','lo_member_ad_accounts','lo_approval_policies','lo_approval_requests',
    'lo_approval_actions','lo_platform_support','lo_support_access_grants','lo_mfa_challenges'
  ]
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
  END LOOP;
END $$;

-- Deny-by-default for PostgREST. The Java API uses the database owner/service connection.
-- Direct client access to these tables remains blocked unless a later policy is added.

-- Backfill existing memberships into system roles after the API seeds org role templates.
-- Role template rows are created lazily by the application on first authenticated access.
