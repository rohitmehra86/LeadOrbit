-- LeadOrbit platform expansion: auth tokens, richer properties, AI, billing, notifications

ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS email_verified BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS email_verified_at TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS lo_auth_tokens (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  purpose TEXT NOT NULL, -- email_verify | password_reset | invite
  org_id TEXT,
  role TEXT,
  email TEXT,
  expires_at TIMESTAMPTZ NOT NULL,
  consumed_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS lo_auth_tokens_user_idx ON lo_auth_tokens (user_id, purpose);

ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS category TEXT NOT NULL DEFAULT 'residential';
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS builder_name TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS address_line TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS bedrooms INT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS bathrooms INT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS area_label TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS amenities TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS project_status TEXT DEFAULT 'upcoming';
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS brochure_url TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS video_url TEXT;

ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS priority TEXT DEFAULT 'medium';
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS budget_label TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS preferred_location TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS requirements TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS quality_score INT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS last_contacted_at TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS lo_ai_usage (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT,
  operation TEXT NOT NULL,
  model TEXT,
  prompt_tokens INT DEFAULT 0,
  completion_tokens INT DEFAULT 0,
  success BOOLEAN NOT NULL DEFAULT true,
  detail TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS lo_ai_usage_org_idx ON lo_ai_usage (org_id, created_at DESC);

CREATE TABLE IF NOT EXISTS lo_creatives (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  property_id TEXT,
  name TEXT NOT NULL,
  placement TEXT,
  primary_text TEXT,
  headline TEXT,
  description TEXT,
  call_to_action TEXT,
  image_url TEXT,
  source TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS lo_creatives_org_idx ON lo_creatives (org_id, created_at DESC);

CREATE TABLE IF NOT EXISTS lo_campaign_proposals (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  property_id TEXT,
  status TEXT NOT NULL DEFAULT 'draft', -- draft | approved | discarded
  input_json TEXT NOT NULL,
  proposal_json TEXT NOT NULL,
  created_by TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS lo_plans (
  id TEXT PRIMARY KEY,
  code TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  price_monthly_paise INT NOT NULL DEFAULT 0,
  price_yearly_paise INT NOT NULL DEFAULT 0,
  max_users INT NOT NULL DEFAULT 3,
  max_leads_month INT NOT NULL DEFAULT 100,
  max_campaigns INT NOT NULL DEFAULT 3,
  max_ai_generations_month INT NOT NULL DEFAULT 50,
  max_storage_mb INT NOT NULL DEFAULT 500,
  active BOOLEAN NOT NULL DEFAULT true
);

INSERT INTO lo_plans (id, code, name, price_monthly_paise, price_yearly_paise, max_users, max_leads_month, max_campaigns, max_ai_generations_month, max_storage_mb)
VALUES
  ('plan_starter', 'starter', 'Starter', 0, 0, 3, 100, 3, 50, 500),
  ('plan_growth', 'growth', 'Growth', 499900, 4999000, 10, 1000, 20, 500, 5000),
  ('plan_scale', 'scale', 'Scale', 1499900, 14999000, 50, 10000, 100, 5000, 50000)
ON CONFLICT (code) DO NOTHING;

CREATE TABLE IF NOT EXISTS lo_subscriptions (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  plan_id TEXT NOT NULL REFERENCES lo_plans(id),
  status TEXT NOT NULL DEFAULT 'trialing', -- trialing | active | past_due | canceled
  billing_cycle TEXT NOT NULL DEFAULT 'monthly',
  trial_ends_at TIMESTAMPTZ,
  current_period_end TIMESTAMPTZ,
  provider TEXT, -- razorpay | stripe | none
  provider_customer_id TEXT,
  provider_subscription_id TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS lo_subscriptions_org_uidx ON lo_subscriptions (org_id);

CREATE TABLE IF NOT EXISTS lo_notifications (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT,
  title TEXT NOT NULL,
  body TEXT,
  kind TEXT NOT NULL DEFAULT 'info',
  read_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS lo_notifications_org_idx ON lo_notifications (org_id, created_at DESC);

ALTER TABLE lo_auth_tokens ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_ai_usage ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_creatives ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_campaign_proposals ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_subscriptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_notifications ENABLE ROW LEVEL SECURITY;
