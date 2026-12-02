-- Harden Meta OAuth pending + enrich org Meta connections (customer-owned accounts).
-- Additive only — preserves existing tokens and connections.

ALTER TABLE lo_meta_oauth_pending
  ADD COLUMN IF NOT EXISTS expires_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS consumed_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS token_kind TEXT NOT NULL DEFAULT 'pending';

UPDATE lo_meta_oauth_pending
SET expires_at = created_at + interval '15 minutes'
WHERE expires_at IS NULL;

ALTER TABLE lo_meta_connections
  ADD COLUMN IF NOT EXISTS business_id TEXT,
  ADD COLUMN IF NOT EXISTS business_name TEXT,
  ADD COLUMN IF NOT EXISTS ig_user_id TEXT,
  ADD COLUMN IF NOT EXISTS ig_username TEXT,
  ADD COLUMN IF NOT EXISTS connected_by_user_id TEXT,
  ADD COLUMN IF NOT EXISTS token_kind TEXT NOT NULL DEFAULT 'unknown',
  ADD COLUMN IF NOT EXISTS scopes_json TEXT,
  ADD COLUMN IF NOT EXISTS connection_label TEXT;

COMMENT ON TABLE lo_meta_connections IS
  'Customer-owned Meta connection. LeadOrbit platform Meta App; customer Ad Account billed by Meta.';
