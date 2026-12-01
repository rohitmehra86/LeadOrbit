-- LeadOrbit SaaS: auth, tenancy, properties, CRM fields, audit
CREATE TABLE IF NOT EXISTS lo_users (
  id TEXT PRIMARY KEY,
  email TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  full_name TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS lo_org_members (
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  role TEXT NOT NULL DEFAULT 'agent', -- owner | admin | agent
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, user_id)
);

CREATE INDEX IF NOT EXISTS lo_org_members_user_idx ON lo_org_members (user_id);

CREATE TABLE IF NOT EXISTS lo_properties (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  location TEXT,
  price_label TEXT,
  description TEXT,
  image_url TEXT,
  status TEXT NOT NULL DEFAULT 'active',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_properties_org_idx ON lo_properties (org_id, created_at DESC);

ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS stage TEXT NOT NULL DEFAULT 'new';
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS assigned_user_id TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS property_id TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS notes TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS next_follow_up TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS lo_lead_activities (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  lead_id TEXT NOT NULL REFERENCES lo_leads(id) ON DELETE CASCADE,
  user_id TEXT,
  activity_type TEXT NOT NULL, -- note | stage_change | assign | call
  body TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_lead_activities_lead_idx ON lo_lead_activities (lead_id, created_at DESC);

CREATE TABLE IF NOT EXISTS lo_audit_log (
  id TEXT PRIMARY KEY,
  org_id TEXT,
  user_id TEXT,
  action TEXT NOT NULL,
  detail TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE lo_users ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_org_members ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_properties ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_lead_activities ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_audit_log ENABLE ROW LEVEL SECURITY;
