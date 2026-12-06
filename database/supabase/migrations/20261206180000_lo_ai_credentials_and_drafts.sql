-- AI BYOK credentials + campaign draft audience persistence
CREATE TABLE IF NOT EXISTS lo_ai_credentials (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT REFERENCES lo_users(id) ON DELETE CASCADE,
  scope TEXT NOT NULL CHECK (scope IN ('organization', 'personal')),
  provider TEXT NOT NULL,
  label TEXT,
  api_key_enc TEXT NOT NULL,
  base_url TEXT,
  default_model TEXT,
  enabled BOOLEAN NOT NULL DEFAULT true,
  last_tested_at TIMESTAMPTZ,
  last_test_ok BOOLEAN,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_ai_credentials_org_idx
  ON lo_ai_credentials (org_id, scope, provider);

CREATE TABLE IF NOT EXISTS lo_ai_model_capabilities (
  id TEXT PRIMARY KEY,
  provider TEXT NOT NULL,
  model_id TEXT NOT NULL,
  display_name TEXT NOT NULL,
  text_generation BOOLEAN NOT NULL DEFAULT true,
  vision BOOLEAN NOT NULL DEFAULT false,
  image_generation BOOLEAN NOT NULL DEFAULT false,
  image_editing BOOLEAN NOT NULL DEFAULT false,
  structured_outputs BOOLEAN NOT NULL DEFAULT false,
  verified_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (provider, model_id)
);

INSERT INTO lo_ai_model_capabilities (id, provider, model_id, display_name, text_generation, vision, image_generation, image_editing, structured_outputs)
VALUES
  ('cap_openai_gpt4omini', 'openai', 'gpt-4o-mini', 'GPT-4o mini', true, true, false, false, true),
  ('cap_openai_gpt4o', 'openai', 'gpt-4o', 'GPT-4o', true, true, false, false, true),
  ('cap_openai_gptimage1', 'openai', 'gpt-image-1', 'GPT Image 1', false, false, true, true, false),
  ('cap_openrouter_gpt4omini', 'openrouter', 'openai/gpt-4o-mini', 'OpenRouter · GPT-4o mini', true, true, false, false, true)
ON CONFLICT (provider, model_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS lo_campaign_drafts (
  id TEXT PRIMARY KEY,
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES lo_users(id) ON DELETE CASCADE,
  property_id TEXT,
  title TEXT,
  step INT NOT NULL DEFAULT 1,
  brief_json TEXT NOT NULL DEFAULT '{}',
  audience_json TEXT NOT NULL DEFAULT '{"type":"FeatureCollection","features":[]}',
  creative_json TEXT NOT NULL DEFAULT '{}',
  status TEXT NOT NULL DEFAULT 'draft',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS lo_campaign_drafts_org_user_idx
  ON lo_campaign_drafts (org_id, user_id, updated_at DESC);

ALTER TABLE lo_ai_credentials ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_ai_model_capabilities ENABLE ROW LEVEL SECURITY;
ALTER TABLE lo_campaign_drafts ENABLE ROW LEVEL SECURITY;
