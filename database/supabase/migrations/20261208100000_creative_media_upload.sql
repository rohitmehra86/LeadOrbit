-- Campaign wizard: customer-uploaded creatives (photo / video / video thumbnail).
-- Drafts reference lo_media_assets.id; signed URLs are minted on demand (never stored).

ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS kind TEXT;
ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS size_bytes BIGINT;
ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS file_name TEXT;
ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS storage_backend TEXT NOT NULL DEFAULT 'supabase';

CREATE INDEX IF NOT EXISTS lo_media_assets_org_kind_idx
  ON lo_media_assets (org_id, kind, created_at DESC);
