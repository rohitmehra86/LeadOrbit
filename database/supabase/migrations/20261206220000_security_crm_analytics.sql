-- Security hardening, lead intelligence, analytics snapshots

-- Store only last-4 for masking — never decrypt on list
ALTER TABLE lo_ai_credentials ADD COLUMN IF NOT EXISTS key_last4 TEXT;

-- Lead scoring (AI predictions clearly labeled)
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_score INT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_segment TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_intent TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_conversion_probability NUMERIC(5,4);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_next_action TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_followup_suggestion TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_score_factors_json TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_scored_at TIMESTAMPTZ;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_human_override_segment TEXT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_feedback TEXT;

-- Non-unique indexes for dedup lookups (existing duplicates are merged in app code)
CREATE INDEX IF NOT EXISTS lo_leads_org_email_idx
  ON lo_leads (org_id, lower(email));

CREATE INDEX IF NOT EXISTS lo_leads_org_phone_idx
  ON lo_leads (org_id, phone);

CREATE TABLE IF NOT EXISTS lo_lead_score_config (
  org_id TEXT PRIMARY KEY REFERENCES lo_orgs(id) ON DELETE CASCADE,
  hot_threshold INT NOT NULL DEFAULT 75,
  warm_threshold INT NOT NULL DEFAULT 45,
  enable_ai BOOLEAN NOT NULL DEFAULT true,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS lo_campaign_insights_cache (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  campaign_id TEXT NOT NULL,
  meta_campaign_id TEXT,
  spend NUMERIC(14,4),
  impressions BIGINT,
  clicks BIGINT,
  ctr NUMERIC(10,6),
  cpc NUMERIC(14,4),
  leads_count INT,
  cost_per_lead NUMERIC(14,4),
  raw_json TEXT,
  unavailable_reason TEXT,
  fetched_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (org_id, campaign_id)
);

CREATE INDEX IF NOT EXISTS lo_campaign_insights_org_idx
  ON lo_campaign_insights_cache (org_id, fetched_at DESC);

-- Explicit deny-by-default RLS (no anon/authenticated policies) for sensitive tables.
-- App access is via service/JDBC role only.
DO $$
DECLARE t TEXT;
BEGIN
  FOREACH t IN ARRAY ARRAY[
    'lo_ai_credentials','lo_ai_jobs','lo_creative_assets','lo_creative_versions',
    'lo_campaign_drafts','lo_ai_usage','lo_ai_usage_limits','lo_lead_score_config',
    'lo_campaign_insights_cache'
  ]
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
  END LOOP;
END $$;
