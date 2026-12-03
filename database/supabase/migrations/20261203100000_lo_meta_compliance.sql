-- Meta Facebook Login compliance: map Meta user id + data deletion requests.

ALTER TABLE lo_meta_connections
  ADD COLUMN IF NOT EXISTS meta_user_id TEXT;

CREATE INDEX IF NOT EXISTS idx_lo_meta_connections_meta_user_id
  ON lo_meta_connections (meta_user_id);

CREATE TABLE IF NOT EXISTS lo_meta_data_deletion_requests (
  id TEXT PRIMARY KEY,
  confirmation_code TEXT NOT NULL UNIQUE,
  meta_user_id TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'completed',
  orgs_affected INT NOT NULL DEFAULT 0,
  detail TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  completed_at TIMESTAMPTZ
);

ALTER TABLE lo_meta_data_deletion_requests ENABLE ROW LEVEL SECURITY;
