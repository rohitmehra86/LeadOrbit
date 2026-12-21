-- Brand kit: the dealer's name, phone and logo, drawn on every ad design and Reel.
-- logo_data is a small PNG data URL (resized in the browser to <= 512 px, capped at 300 KB by the API).

CREATE TABLE IF NOT EXISTS lo_org_brand (
  org_id TEXT PRIMARY KEY REFERENCES lo_orgs(id) ON DELETE CASCADE,
  business_name TEXT,
  phone TEXT,
  show_phone BOOLEAN NOT NULL DEFAULT TRUE,
  logo_data TEXT,
  updated_by TEXT,
  updated_at TIMESTAMPTZ DEFAULT now()
);

-- Backend access only (service role bypasses RLS); PostgREST client roles get nothing.
ALTER TABLE lo_org_brand ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE lo_org_brand FROM PUBLIC;
REVOKE ALL ON TABLE lo_org_brand FROM anon;
REVOKE ALL ON TABLE lo_org_brand FROM authenticated;
GRANT ALL ON TABLE lo_org_brand TO postgres;
GRANT ALL ON TABLE lo_org_brand TO service_role;
