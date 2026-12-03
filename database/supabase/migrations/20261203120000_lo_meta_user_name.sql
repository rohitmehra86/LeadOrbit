-- Store Facebook display name alongside Meta user id for connection status UI / audits.

ALTER TABLE lo_meta_connections
  ADD COLUMN IF NOT EXISTS meta_user_name TEXT;
