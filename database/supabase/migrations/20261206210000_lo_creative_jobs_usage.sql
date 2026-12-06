-- Creative versions, durable AI image jobs, richer usage tracking

CREATE TABLE IF NOT EXISTS lo_creative_assets (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  campaign_id TEXT,
  property_id TEXT,
  name TEXT NOT NULL,
  placement TEXT NOT NULL DEFAULT 'facebook_feed',
  primary_text TEXT,
  headline TEXT,
  description TEXT,
  call_to_action TEXT,
  image_url TEXT,
  image_storage_path TEXT,
  source TEXT,
  status TEXT NOT NULL DEFAULT 'draft',
  approved_at TIMESTAMPTZ,
  created_by TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_creative_assets_org_idx
  ON lo_creative_assets (org_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS lo_creative_versions (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  asset_id TEXT NOT NULL REFERENCES lo_creative_assets(id) ON DELETE CASCADE,
  version_num INT NOT NULL,
  primary_text TEXT,
  headline TEXT,
  description TEXT,
  call_to_action TEXT,
  image_url TEXT,
  image_storage_path TEXT,
  placement TEXT,
  meta_json TEXT NOT NULL DEFAULT '{}',
  created_by TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (asset_id, version_num)
);

CREATE TABLE IF NOT EXISTS lo_ai_jobs (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL,
  job_type TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'queued',
  provider TEXT,
  model TEXT,
  idempotency_key TEXT,
  input_json TEXT NOT NULL DEFAULT '{}',
  result_json TEXT NOT NULL DEFAULT '{}',
  error_message TEXT,
  progress INT NOT NULL DEFAULT 0,
  attempts INT NOT NULL DEFAULT 0,
  max_attempts INT NOT NULL DEFAULT 3,
  asset_id TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  started_at TIMESTAMPTZ,
  completed_at TIMESTAMPTZ,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (org_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS lo_ai_jobs_org_status_idx
  ON lo_ai_jobs (org_id, status, created_at DESC);

-- Extend usage with provider/feature/cost when columns missing
DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_name = 'lo_ai_usage' AND column_name = 'provider'
  ) THEN
    ALTER TABLE lo_ai_usage ADD COLUMN provider TEXT;
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_name = 'lo_ai_usage' AND column_name = 'feature'
  ) THEN
    ALTER TABLE lo_ai_usage ADD COLUMN feature TEXT;
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_name = 'lo_ai_usage' AND column_name = 'campaign_id'
  ) THEN
    ALTER TABLE lo_ai_usage ADD COLUMN campaign_id TEXT;
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_name = 'lo_ai_usage' AND column_name = 'estimated_cost_usd'
  ) THEN
    ALTER TABLE lo_ai_usage ADD COLUMN estimated_cost_usd NUMERIC(12, 6);
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_name = 'lo_ai_usage' AND column_name = 'image_ops'
  ) THEN
    ALTER TABLE lo_ai_usage ADD COLUMN image_ops INT NOT NULL DEFAULT 0;
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS lo_ai_usage_limits (
  org_id TEXT PRIMARY KEY REFERENCES lo_orgs(id) ON DELETE CASCADE,
  monthly_request_limit INT NOT NULL DEFAULT 500,
  monthly_image_limit INT NOT NULL DEFAULT 50,
  monthly_budget_usd NUMERIC(12, 2),
  alert_at_percent INT NOT NULL DEFAULT 80,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE lo_creative_assets ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_creative_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_ai_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_ai_usage_limits ENABLE ROW LEVEL SECURITY;
