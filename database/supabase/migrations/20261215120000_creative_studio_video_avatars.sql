-- Creative Studio: video assets, AI creators (HeyGen), video usage quotas

ALTER TABLE lo_creative_assets
  ADD COLUMN IF NOT EXISTS media_kind TEXT NOT NULL DEFAULT 'image';

ALTER TABLE lo_creative_assets
  ADD COLUMN IF NOT EXISTS video_url TEXT;

ALTER TABLE lo_creative_assets
  ADD COLUMN IF NOT EXISTS duration_sec INT;

ALTER TABLE lo_creative_assets
  ADD COLUMN IF NOT EXISTS meta_json TEXT NOT NULL DEFAULT '{}';

CREATE INDEX IF NOT EXISTS lo_creative_assets_org_kind_idx
  ON lo_creative_assets (org_id, media_kind, updated_at DESC);

CREATE TABLE IF NOT EXISTS lo_ai_creators (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  display_name TEXT NOT NULL,
  profile_photo_url TEXT,
  reference_media_url TEXT,
  reference_media_path TEXT,
  voice_id TEXT,
  language TEXT NOT NULL DEFAULT 'en',
  description TEXT,
  provider TEXT NOT NULL DEFAULT 'heygen',
  provider_avatar_id TEXT,
  status TEXT NOT NULL DEFAULT 'draft',
  consent_accepted BOOLEAN NOT NULL DEFAULT FALSE,
  consent_text TEXT,
  consent_at TIMESTAMPTZ,
  consent_by TEXT,
  error_message TEXT,
  created_by TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_ai_creators_org_idx
  ON lo_ai_creators (org_id, updated_at DESC);

ALTER TABLE lo_ai_usage
  ADD COLUMN IF NOT EXISTS video_ops INT NOT NULL DEFAULT 0;

ALTER TABLE lo_ai_usage_limits
  ADD COLUMN IF NOT EXISTS monthly_video_limit INT NOT NULL DEFAULT 10;

ALTER TABLE lo_ai_creators ENABLE ROW LEVEL SECURITY;
