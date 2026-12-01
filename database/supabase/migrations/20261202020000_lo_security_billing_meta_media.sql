-- Security sessions, billing events, meta webhook idempotency, media assets
-- Intended for the LeadOrbit linked Supabase project (staging). Review before any separate production project.

CREATE TABLE IF NOT EXISTS lo_sessions (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  expires_at TIMESTAMPTZ NOT NULL,
  revoked_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS lo_sessions_user_idx ON lo_sessions (user_id);

CREATE TABLE IF NOT EXISTS lo_billing_events (
  id TEXT PRIMARY KEY,
  provider TEXT NOT NULL,
  event_hash TEXT NOT NULL,
  payload TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (provider, event_hash)
);

CREATE TABLE IF NOT EXISTS lo_meta_webhook_events (
  id TEXT PRIMARY KEY,
  leadgen_id TEXT NOT NULL UNIQUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS lo_media_assets (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  property_id TEXT,
  path TEXT NOT NULL,
  public_url TEXT,
  content_type TEXT,
  created_by TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS lo_media_assets_org_idx ON lo_media_assets (org_id, created_at DESC);

ALTER TABLE lo_sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_billing_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_meta_webhook_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_media_assets ENABLE ROW LEVEL SECURITY;
