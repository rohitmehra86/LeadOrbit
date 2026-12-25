-- Saved Meta results so campaign pages load from LeadOrbit instead of waiting for Facebook.
-- cache_key: 'overview' (campaign list) or 'perf:<meta campaign id>'. payload is the JSON the
-- API returns. Refreshed in the background every ~15 minutes and cleared on edit/pause/delete.

CREATE TABLE IF NOT EXISTS lo_meta_cache (
  org_id TEXT NOT NULL REFERENCES lo_orgs(id) ON DELETE CASCADE,
  cache_key TEXT NOT NULL,
  payload TEXT NOT NULL,
  fetched_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, cache_key)
);

-- Backend access only (service role bypasses RLS); PostgREST client roles get nothing.
ALTER TABLE lo_meta_cache ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE lo_meta_cache FROM PUBLIC;
REVOKE ALL ON TABLE lo_meta_cache FROM anon;
REVOKE ALL ON TABLE lo_meta_cache FROM authenticated;
GRANT ALL ON TABLE lo_meta_cache TO postgres;
GRANT ALL ON TABLE lo_meta_cache TO service_role;
