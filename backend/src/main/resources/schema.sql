CREATE TABLE IF NOT EXISTS lo_orgs (
  id VARCHAR(64) PRIMARY KEY,
  name VARCHAR(255) NOT NULL,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_meta_connections (
  org_id VARCHAR(64) PRIMARY KEY,
  access_token CLOB NOT NULL,
  page_access_token CLOB,
  ad_account_id VARCHAR(64),
  page_id VARCHAR(64),
  pixel_id VARCHAR(64),
  lead_gen_form_id VARCHAR(64),
  token_expires_at TIMESTAMP,
  business_id VARCHAR(64),
  business_name VARCHAR(255),
  ig_user_id VARCHAR(64),
  ig_username VARCHAR(255),
  connected_by_user_id VARCHAR(64),
  token_kind VARCHAR(32) DEFAULT 'unknown',
  scopes_json CLOB,
  connection_label VARCHAR(255),
  meta_user_id VARCHAR(64),
  meta_user_name VARCHAR(255),
  leadgen_sub_status VARCHAR(32) DEFAULT 'none',
  leadgen_subscribed_fields VARCHAR(255),
  leadgen_last_attempt_at TIMESTAMP,
  leadgen_last_success_at TIMESTAMP,
  leadgen_last_error_code VARCHAR(64),
  leadgen_last_error_message CLOB,
  leadgen_retry_status VARCHAR(32),
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_meta_data_deletion_requests (
  id VARCHAR(64) PRIMARY KEY,
  confirmation_code VARCHAR(64) NOT NULL UNIQUE,
  meta_user_id VARCHAR(64) NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'completed',
  orgs_affected INT NOT NULL DEFAULT 0,
  detail CLOB,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  completed_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_meta_oauth_pending (
  nonce VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  access_token CLOB NOT NULL,
  token_kind VARCHAR(32) DEFAULT 'pending',
  expires_at TIMESTAMP,
  consumed_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_landing_pages (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  campaign_id VARCHAR(64),
  slug VARCHAR(128) NOT NULL,
  title VARCHAR(255) NOT NULL,
  headline VARCHAR(512),
  body_text CLOB,
  status VARCHAR(32) NOT NULL DEFAULT 'published',
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (org_id, slug)
);

CREATE TABLE IF NOT EXISTS lo_leads (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  campaign_id VARCHAR(64),
  page_id VARCHAR(64),
  full_name VARCHAR(255),
  email VARCHAR(255),
  phone VARCHAR(64),
  source VARCHAR(64) DEFAULT 'landing_page',
  payload CLOB,
  meta_leadgen_id VARCHAR(128),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_meta_launch_plans (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  local_campaign_id VARCHAR(64),
  name VARCHAR(255) NOT NULL,
  geo VARCHAR(255),
  budget_amount DECIMAL(12, 2),
  currency VARCHAR(8),
  primary_text CLOB,
  headline VARCHAR(512),
  landing_page_url VARCHAR(1024),
  meta_campaign_id VARCHAR(64),
  meta_adset_id VARCHAR(64),
  meta_ad_id VARCHAR(64),
  status VARCHAR(64) DEFAULT 'draft',
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_users (
  id VARCHAR(64) PRIMARY KEY,
  email VARCHAR(255) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  full_name VARCHAR(255) NOT NULL,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_org_members (
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  role VARCHAR(32) NOT NULL DEFAULT 'agent',
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (org_id, user_id)
);

CREATE TABLE IF NOT EXISTS lo_properties (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  name VARCHAR(255) NOT NULL,
  location VARCHAR(255),
  price_label VARCHAR(128),
  description CLOB,
  image_url VARCHAR(1024),
  status VARCHAR(32) NOT NULL DEFAULT 'active',
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_lead_activities (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  lead_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64),
  activity_type VARCHAR(64) NOT NULL,
  body CLOB,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_audit_log (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64),
  user_id VARCHAR(64),
  action VARCHAR(128) NOT NULL,
  detail CLOB,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS stage VARCHAR(32) DEFAULT 'new';
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS assigned_user_id VARCHAR(64);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS property_id VARCHAR(64);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS notes CLOB;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS next_follow_up TIMESTAMP;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS priority VARCHAR(32) DEFAULT 'medium';
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS budget_label VARCHAR(128);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS preferred_location VARCHAR(255);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS requirements CLOB;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS quality_score INT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS last_contacted_at TIMESTAMP;

ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS email_verified BOOLEAN DEFAULT FALSE;
ALTER TABLE lo_users ADD COLUMN IF NOT EXISTS email_verified_at TIMESTAMP;

ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS category VARCHAR(64) DEFAULT 'residential';
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS builder_name VARCHAR(255);
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS address_line VARCHAR(512);
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS bedrooms INT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS bathrooms INT;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS area_label VARCHAR(128);
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS amenities CLOB;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS project_status VARCHAR(64) DEFAULT 'upcoming';
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS brochure_url VARCHAR(1024);
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS video_url VARCHAR(1024);

CREATE TABLE IF NOT EXISTS lo_auth_tokens (
  id VARCHAR(64) PRIMARY KEY,
  user_id VARCHAR(64) NOT NULL,
  token_hash VARCHAR(128) NOT NULL UNIQUE,
  purpose VARCHAR(64) NOT NULL,
  org_id VARCHAR(64),
  role VARCHAR(32),
  email VARCHAR(255),
  expires_at TIMESTAMP NOT NULL,
  consumed_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_ai_usage (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64),
  operation VARCHAR(64) NOT NULL,
  model VARCHAR(128),
  prompt_tokens INT DEFAULT 0,
  completion_tokens INT DEFAULT 0,
  success BOOLEAN DEFAULT TRUE,
  detail CLOB,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_creatives (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  property_id VARCHAR(64),
  name VARCHAR(255) NOT NULL,
  placement VARCHAR(64),
  primary_text CLOB,
  headline VARCHAR(512),
  description CLOB,
  call_to_action VARCHAR(64),
  image_url VARCHAR(1024),
  source VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_campaign_proposals (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  property_id VARCHAR(64),
  status VARCHAR(32) NOT NULL DEFAULT 'draft',
  input_json CLOB NOT NULL,
  proposal_json CLOB NOT NULL,
  created_by VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_plans (
  id VARCHAR(64) PRIMARY KEY,
  code VARCHAR(64) NOT NULL UNIQUE,
  name VARCHAR(128) NOT NULL,
  price_monthly_paise INT NOT NULL DEFAULT 0,
  price_yearly_paise INT NOT NULL DEFAULT 0,
  max_users INT NOT NULL DEFAULT 3,
  max_leads_month INT NOT NULL DEFAULT 100,
  max_campaigns INT NOT NULL DEFAULT 3,
  max_ai_generations_month INT NOT NULL DEFAULT 50,
  max_storage_mb INT NOT NULL DEFAULT 500,
  active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS lo_subscriptions (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  plan_id VARCHAR(64) NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'trialing',
  billing_cycle VARCHAR(32) NOT NULL DEFAULT 'monthly',
  trial_ends_at TIMESTAMP,
  current_period_end TIMESTAMP,
  provider VARCHAR(32),
  provider_customer_id VARCHAR(128),
  provider_subscription_id VARCHAR(128),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_notifications (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64),
  title VARCHAR(255) NOT NULL,
  body CLOB,
  kind VARCHAR(64) NOT NULL DEFAULT 'info',
  read_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_sessions (
  id VARCHAR(64) PRIMARY KEY,
  user_id VARCHAR(64) NOT NULL,
  expires_at TIMESTAMP NOT NULL,
  revoked_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_billing_events (
  id VARCHAR(64) PRIMARY KEY,
  provider VARCHAR(32) NOT NULL,
  event_hash VARCHAR(128) NOT NULL,
  payload CLOB,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (provider, event_hash)
);

CREATE TABLE IF NOT EXISTS lo_meta_webhook_events (
  id VARCHAR(64) PRIMARY KEY,
  leadgen_id VARCHAR(128) NOT NULL UNIQUE,
  status VARCHAR(32) NOT NULL DEFAULT 'RECEIVED',
  org_id VARCHAR(64),
  page_id VARCHAR(64),
  form_id VARCHAR(64),
  attempt_count INT NOT NULL DEFAULT 0,
  max_attempts INT NOT NULL DEFAULT 8,
  next_attempt_at TIMESTAMP,
  last_error CLOB,
  processing_started_at TIMESTAMP,
  succeeded_at TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  payload_json CLOB,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Upgrade older local H2 files: CREATE TABLE IF NOT EXISTS does not add columns that were introduced later.
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS status VARCHAR(32) DEFAULT 'SUCCEEDED' NOT NULL;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS org_id VARCHAR(64);
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS page_id VARCHAR(64);
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS form_id VARCHAR(64);
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS attempt_count INT DEFAULT 0 NOT NULL;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS max_attempts INT DEFAULT 8 NOT NULL;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS last_error CLOB;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS processing_started_at TIMESTAMP;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS succeeded_at TIMESTAMP;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE lo_meta_webhook_events ADD COLUMN IF NOT EXISTS payload_json CLOB;
-- Lead page thank-you screen: "Chat on WhatsApp" button (digits with country code, e.g. 919876543210).
ALTER TABLE lo_landing_pages ADD COLUMN IF NOT EXISTS whatsapp_number VARCHAR(32);

CREATE TABLE IF NOT EXISTS lo_media_assets (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  property_id VARCHAR(64),
  path VARCHAR(1024) NOT NULL,
  public_url VARCHAR(2048),
  content_type VARCHAR(128),
  created_by VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Campaign wizard creative uploads (photo / video / video thumbnail).
ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS kind VARCHAR(32);
ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS size_bytes BIGINT;
ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS file_name VARCHAR(255);
ALTER TABLE lo_media_assets ADD COLUMN IF NOT EXISTS storage_backend VARCHAR(32) DEFAULT 'supabase';

MERGE INTO lo_plans (id, code, name, price_monthly_paise, price_yearly_paise, max_users, max_leads_month, max_campaigns, max_ai_generations_month, max_storage_mb, active)
KEY(code)
VALUES
  ('plan_starter', 'starter', 'Starter', 0, 0, 3, 100, 3, 50, 500, TRUE),
  ('plan_growth', 'growth', 'Growth', 499900, 4999000, 10, 1000, 20, 500, 5000, TRUE),
  ('plan_scale', 'scale', 'Scale', 1499900, 14999000, 50, 10000, 100, 5000, 50000, TRUE);

INSERT INTO lo_orgs (id, name)
SELECT '33333333-3333-4333-8333-333333333333', 'Demo Org'
WHERE NOT EXISTS (
  SELECT 1 FROM lo_orgs WHERE id = '33333333-3333-4333-8333-333333333333'
);

-- AI jobs / credentials / intelligence (H2 test + local bootstrap)
CREATE TABLE IF NOT EXISTS lo_ai_credentials (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64),
  scope VARCHAR(32) NOT NULL,
  provider VARCHAR(64) NOT NULL,
  label VARCHAR(255),
  api_key_enc CLOB NOT NULL,
  base_url VARCHAR(512),
  default_model VARCHAR(128),
  enabled BOOLEAN DEFAULT TRUE,
  last_tested_at TIMESTAMP,
  last_test_ok BOOLEAN,
  key_last4 VARCHAR(8),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_ai_jobs (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64),
  job_type VARCHAR(64) NOT NULL,
  status VARCHAR(32) NOT NULL,
  provider VARCHAR(64),
  model VARCHAR(128),
  idempotency_key VARCHAR(128),
  input_json CLOB,
  result_json CLOB,
  error_message CLOB,
  progress INT DEFAULT 0,
  attempts INT DEFAULT 0,
  max_attempts INT DEFAULT 3,
  asset_id VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  started_at TIMESTAMP,
  completed_at TIMESTAMP,
  updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_lead_score_config (
  org_id VARCHAR(64) PRIMARY KEY,
  hot_threshold INT DEFAULT 75,
  warm_threshold INT DEFAULT 45,
  enable_ai BOOLEAN DEFAULT TRUE,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lo_campaign_insights_cache (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  campaign_id VARCHAR(64) NOT NULL,
  meta_campaign_id VARCHAR(128),
  spend DECIMAL(14,4),
  impressions BIGINT,
  clicks BIGINT,
  ctr DECIMAL(10,6),
  cpc DECIMAL(14,4),
  leads_count INT,
  cost_per_lead DECIMAL(14,4),
  raw_json CLOB,
  unavailable_reason VARCHAR(512),
  fetched_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS meta_leadgen_id VARCHAR(128);
CREATE UNIQUE INDEX IF NOT EXISTS lo_leads_org_meta_leadgen_uidx
  ON lo_leads (org_id, meta_leadgen_id);

ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_score INT;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_segment VARCHAR(32);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_intent VARCHAR(128);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_conversion_probability DECIMAL(5,4);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_next_action CLOB;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_followup_suggestion CLOB;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_score_factors_json CLOB;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_scored_at TIMESTAMP;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_human_override_segment VARCHAR(32);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS ai_feedback CLOB;

ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS property_type VARCHAR(64);
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS rera_number VARCHAR(128);
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS developer_name VARCHAR(255);
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS amenities_json CLOB;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS features_json CLOB;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS photos_json CLOB;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS documents_json CLOB;
ALTER TABLE lo_properties ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS lo_notification_prefs (
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  email_leads BOOLEAN DEFAULT TRUE,
  email_campaigns BOOLEAN DEFAULT TRUE,
  email_billing BOOLEAN DEFAULT TRUE,
  email_ai_jobs BOOLEAN DEFAULT TRUE,
  in_app_enabled BOOLEAN DEFAULT TRUE,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (org_id, user_id)
);

CREATE TABLE IF NOT EXISTS lo_campaign_drafts (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  property_id VARCHAR(64),
  title VARCHAR(255),
  step INT NOT NULL DEFAULT 1,
  brief_json CLOB NOT NULL,
  audience_json CLOB NOT NULL,
  creative_json CLOB NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'draft',
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS lo_campaign_drafts_org_user_idx
  ON lo_campaign_drafts (org_id, user_id, updated_at);

-- Creative Studio + AI usage (mirrors Supabase migrations 20261206180000 / 20261206210000;
-- without these the Studio page fails locally with "bad SQL grammar").
CREATE TABLE IF NOT EXISTS lo_creative_assets (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  campaign_id VARCHAR(64),
  property_id VARCHAR(64),
  name VARCHAR(255) NOT NULL,
  placement VARCHAR(64) DEFAULT 'facebook_feed' NOT NULL,
  primary_text CLOB,
  headline VARCHAR(512),
  description CLOB,
  call_to_action VARCHAR(64),
  image_url VARCHAR(2048),
  image_storage_path VARCHAR(1024),
  media_kind VARCHAR(32) DEFAULT 'image' NOT NULL,
  video_url VARCHAR(2048),
  duration_sec INT,
  meta_json CLOB DEFAULT '{}' NOT NULL,
  source VARCHAR(64),
  status VARCHAR(32) DEFAULT 'draft' NOT NULL,
  approved_at TIMESTAMP,
  created_by VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS lo_creative_assets_org_idx
  ON lo_creative_assets (org_id, updated_at);

CREATE TABLE IF NOT EXISTS lo_creative_versions (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  asset_id VARCHAR(64) NOT NULL,
  version_num INT NOT NULL,
  primary_text CLOB,
  headline VARCHAR(512),
  description CLOB,
  call_to_action VARCHAR(64),
  image_url VARCHAR(2048),
  image_storage_path VARCHAR(1024),
  placement VARCHAR(64),
  meta_json CLOB DEFAULT '{}' NOT NULL,
  created_by VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
  UNIQUE (asset_id, version_num)
);

CREATE TABLE IF NOT EXISTS lo_ai_usage_limits (
  org_id VARCHAR(64) PRIMARY KEY,
  monthly_request_limit INT DEFAULT 500 NOT NULL,
  monthly_image_limit INT DEFAULT 50 NOT NULL,
  monthly_budget_usd DECIMAL(12,2),
  alert_at_percent INT DEFAULT 80 NOT NULL,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);

ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS provider VARCHAR(64);
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS feature VARCHAR(64);
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS campaign_id VARCHAR(64);
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS estimated_cost_usd DECIMAL(12,6);
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS image_ops INT DEFAULT 0 NOT NULL;

ALTER TABLE lo_creative_assets ADD COLUMN IF NOT EXISTS media_kind VARCHAR(32) DEFAULT 'image' NOT NULL;
ALTER TABLE lo_creative_assets ADD COLUMN IF NOT EXISTS video_url VARCHAR(2048);
ALTER TABLE lo_creative_assets ADD COLUMN IF NOT EXISTS duration_sec INT;
ALTER TABLE lo_creative_assets ADD COLUMN IF NOT EXISTS meta_json CLOB DEFAULT '{}' NOT NULL;
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS video_ops INT DEFAULT 0 NOT NULL;
ALTER TABLE lo_ai_usage_limits ADD COLUMN IF NOT EXISTS monthly_video_limit INT DEFAULT 10 NOT NULL;

CREATE TABLE IF NOT EXISTS lo_ai_creators (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL,
  display_name VARCHAR(255) NOT NULL,
  profile_photo_url VARCHAR(2048),
  reference_media_url VARCHAR(2048),
  reference_media_path VARCHAR(1024),
  voice_id VARCHAR(128),
  language VARCHAR(16) DEFAULT 'en' NOT NULL,
  description CLOB,
  provider VARCHAR(64) DEFAULT 'heygen' NOT NULL,
  provider_avatar_id VARCHAR(255),
  status VARCHAR(32) DEFAULT 'draft' NOT NULL,
  consent_accepted BOOLEAN DEFAULT FALSE NOT NULL,
  consent_text CLOB,
  consent_at TIMESTAMP,
  consent_by VARCHAR(64),
  error_message CLOB,
  created_by VARCHAR(64),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);

ALTER TABLE lo_ai_creators ADD COLUMN IF NOT EXISTS revoked_at TIMESTAMP;
ALTER TABLE lo_ai_creators ADD COLUMN IF NOT EXISTS revoked_by VARCHAR(64);
ALTER TABLE lo_ai_creators ADD COLUMN IF NOT EXISTS consent_revoked_at TIMESTAMP;
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS actual_cost_usd DECIMAL(12,6);
ALTER TABLE lo_ai_usage ADD COLUMN IF NOT EXISTS cost_source VARCHAR(32);
ALTER TABLE lo_creative_assets ADD COLUMN IF NOT EXISTS media_storage_path VARCHAR(1024);

-- H2/local: unique when key present (PostgreSQL migration uses partial unique index).
CREATE UNIQUE INDEX IF NOT EXISTS lo_ai_usage_org_idem_uidx
  ON lo_ai_usage (org_id, idempotency_key);

CREATE TABLE IF NOT EXISTS lo_heygen_webhook_events (
  event_id VARCHAR(128) PRIMARY KEY,
  delivery_id VARCHAR(128),
  event_type VARCHAR(128),
  org_id VARCHAR(64),
  job_id VARCHAR(64),
  payload_json CLOB,
  processed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);


CREATE TABLE IF NOT EXISTS lo_ai_model_capabilities (
  id VARCHAR(64) PRIMARY KEY,
  provider VARCHAR(64) NOT NULL,
  model_id VARCHAR(128) NOT NULL,
  display_name VARCHAR(255) NOT NULL,
  text_generation BOOLEAN DEFAULT TRUE NOT NULL,
  vision BOOLEAN DEFAULT FALSE NOT NULL,
  image_generation BOOLEAN DEFAULT FALSE NOT NULL,
  image_editing BOOLEAN DEFAULT FALSE NOT NULL,
  structured_outputs BOOLEAN DEFAULT FALSE NOT NULL,
  verified_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
  UNIQUE (provider, model_id)
);

MERGE INTO lo_ai_model_capabilities
  (id, provider, model_id, display_name, text_generation, vision, image_generation, image_editing, structured_outputs)
  KEY (id)
VALUES
  ('cap_openai_gpt4omini', 'openai', 'gpt-4o-mini', 'GPT-4o mini', TRUE, TRUE, FALSE, FALSE, TRUE),
  ('cap_openai_gpt4o', 'openai', 'gpt-4o', 'GPT-4o', TRUE, TRUE, FALSE, FALSE, TRUE),
  ('cap_openai_gptimage1', 'openai', 'gpt-image-1', 'GPT Image 1 (retired)', FALSE, FALSE, TRUE, TRUE, FALSE),
  ('cap_openai_gptimage25_sunburst', 'openai', 'gpt-image-2.5-sunburst', 'GPT Image 2.5 Sunburst', FALSE, FALSE, TRUE, TRUE, FALSE),
  ('cap_openai_gptimage25_flare', 'openai', 'gpt-image-2.5-flare', 'GPT Image 2.5 Flare', FALSE, FALSE, TRUE, TRUE, FALSE),
  ('cap_openrouter_gpt4omini', 'openrouter', 'openai/gpt-4o-mini', 'OpenRouter - GPT-4o mini', TRUE, TRUE, FALSE, FALSE, TRUE);

-- Brand kit: the dealer's name, phone and logo, drawn on every ad design and Reel.
-- logo_data is a small PNG data URL (resized in the browser), so canvases can draw it without CORS.
CREATE TABLE IF NOT EXISTS lo_org_brand (
  org_id VARCHAR(64) PRIMARY KEY,
  business_name VARCHAR(80),
  phone VARCHAR(32),
  show_phone BOOLEAN DEFAULT TRUE NOT NULL,
  logo_data CLOB,
  updated_by VARCHAR(64),
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Saved Meta results (campaign list overview, one campaign's performance) so pages load from
-- LeadOrbit instead of waiting for Facebook. Refreshed in the background; cleared on edits.
CREATE TABLE IF NOT EXISTS lo_meta_cache (
  org_id VARCHAR(64) NOT NULL,
  cache_key VARCHAR(128) NOT NULL,
  payload CLOB NOT NULL,
  fetched_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
  PRIMARY KEY (org_id, cache_key)
);
