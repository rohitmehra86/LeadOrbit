-- Creative Studio production hardening: revoke audit, usage idempotency, HeyGen webhook dedupe

ALTER TABLE lo_ai_creators
  ADD COLUMN IF NOT EXISTS revoked_at TIMESTAMPTZ;

ALTER TABLE lo_ai_creators
  ADD COLUMN IF NOT EXISTS revoked_by TEXT;

ALTER TABLE lo_ai_creators
  ADD COLUMN IF NOT EXISTS consent_revoked_at TIMESTAMPTZ;

ALTER TABLE lo_ai_usage
  ADD COLUMN IF NOT EXISTS idempotency_key TEXT;

ALTER TABLE lo_ai_usage
  ADD COLUMN IF NOT EXISTS actual_cost_usd NUMERIC(12,6);

ALTER TABLE lo_ai_usage
  ADD COLUMN IF NOT EXISTS cost_source TEXT;

-- One usage row per org+idempotency key (null keys remain allowed for legacy rows).
CREATE UNIQUE INDEX IF NOT EXISTS lo_ai_usage_org_idem_uidx
  ON lo_ai_usage (org_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

ALTER TABLE lo_creative_assets
  ADD COLUMN IF NOT EXISTS media_storage_path TEXT;

ALTER TABLE lo_ai_usage_limits
  ADD COLUMN IF NOT EXISTS monthly_video_limit INT NOT NULL DEFAULT 10;

CREATE TABLE IF NOT EXISTS lo_heygen_webhook_events (
  event_id TEXT PRIMARY KEY,
  delivery_id TEXT,
  event_type TEXT,
  org_id TEXT,
  job_id TEXT,
  payload_json TEXT,
  processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_heygen_webhook_events_job_idx
  ON lo_heygen_webhook_events (job_id)
  WHERE job_id IS NOT NULL;

-- Backend/service-role only: enable RLS immediately (no client policies).
-- Full REVOKE/GRANT hardening is in 20261215200000_creative_studio_rls_webhook_creators.sql.
ALTER TABLE lo_heygen_webhook_events ENABLE ROW LEVEL SECURITY;
