-- Meta Page leadgen subscription + durable webhook processing
-- Review before applying to any environment beyond LeadOrbit staging.

ALTER TABLE lo_meta_connections
  ADD COLUMN IF NOT EXISTS page_access_token TEXT,
  ADD COLUMN IF NOT EXISTS leadgen_sub_status TEXT NOT NULL DEFAULT 'none',
  ADD COLUMN IF NOT EXISTS leadgen_subscribed_fields TEXT,
  ADD COLUMN IF NOT EXISTS leadgen_last_attempt_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS leadgen_last_success_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS leadgen_last_error_code TEXT,
  ADD COLUMN IF NOT EXISTS leadgen_last_error_message TEXT,
  ADD COLUMN IF NOT EXISTS leadgen_retry_status TEXT;

ALTER TABLE lo_meta_webhook_events
  ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'SUCCEEDED',
  ADD COLUMN IF NOT EXISTS org_id TEXT,
  ADD COLUMN IF NOT EXISTS page_id TEXT,
  ADD COLUMN IF NOT EXISTS form_id TEXT,
  ADD COLUMN IF NOT EXISTS attempt_count INT NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS max_attempts INT NOT NULL DEFAULT 8,
  ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS last_error TEXT,
  ADD COLUMN IF NOT EXISTS processing_started_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS succeeded_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  ADD COLUMN IF NOT EXISTS payload_json TEXT;

-- Existing rows were claim-before-success inserts; treat as succeeded historically.
UPDATE lo_meta_webhook_events
SET status = 'SUCCEEDED',
    succeeded_at = COALESCE(succeeded_at, created_at),
    updated_at = COALESCE(updated_at, created_at)
WHERE status IS NULL OR status = 'SUCCEEDED';

CREATE INDEX IF NOT EXISTS lo_meta_webhook_events_status_next_idx
  ON lo_meta_webhook_events (status, next_attempt_at);

CREATE INDEX IF NOT EXISTS lo_meta_connections_page_idx
  ON lo_meta_connections (page_id);

-- Idempotent CRM lead creation keyed by Meta leadgen_id (per org)
ALTER TABLE lo_leads
  ADD COLUMN IF NOT EXISTS meta_leadgen_id TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS lo_leads_org_meta_leadgen_uidx
  ON lo_leads (org_id, meta_leadgen_id)
  WHERE meta_leadgen_id IS NOT NULL;
