-- H2-compatible SaaS extensions (also applied via spring.sql.init for local)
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

-- Lead CRM columns (H2: ignore if already present via ALTER — use separate statements)
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS stage VARCHAR(32) DEFAULT 'new';
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS assigned_user_id VARCHAR(64);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS property_id VARCHAR(64);
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS notes CLOB;
ALTER TABLE lo_leads ADD COLUMN IF NOT EXISTS next_follow_up TIMESTAMP;
