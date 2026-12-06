-- Full property attributes + notification preferences

ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS property_type TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS rera_number TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS developer_name TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS amenities_json TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS features_json TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS photos_json TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS documents_json TEXT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ DEFAULT now();

-- Prefer developer_name; keep builder_name for backward compatibility
UPDATE lo_properties SET developer_name = builder_name
WHERE developer_name IS NULL AND builder_name IS NOT NULL;

CREATE TABLE IF NOT EXISTS lo_notification_prefs (
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL,
  email_leads BOOLEAN NOT NULL DEFAULT true,
  email_campaigns BOOLEAN NOT NULL DEFAULT true,
  email_billing BOOLEAN NOT NULL DEFAULT true,
  email_ai_jobs BOOLEAN NOT NULL DEFAULT true,
  in_app_enabled BOOLEAN NOT NULL DEFAULT true,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, user_id)
);

CREATE INDEX IF NOT EXISTS lo_notifications_user_unread_idx
  ON lo_notifications (org_id, user_id, created_at DESC)
  WHERE read_at IS NULL;

ALTER TABLE lo_notifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_notifications FORCE ROW LEVEL SECURITY;
ALTER TABLE lo_notification_prefs ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_notification_prefs FORCE ROW LEVEL SECURITY;
