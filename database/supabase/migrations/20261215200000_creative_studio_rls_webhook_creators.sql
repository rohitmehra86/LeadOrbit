-- Creative Studio security remediation (pending apply with 20261215 Studio set).
-- Backend access: Spring uses the database role / Supabase service_role, which bypasses RLS.
-- PostgREST anon/authenticated must not read or mutate webhook events or AI creators.

ALTER TABLE IF EXISTS lo_heygen_webhook_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS lo_ai_creators ENABLE ROW LEVEL SECURITY;

-- Explicitly deny client API roles (defense in depth; RLS with no policies already denies).
REVOKE ALL ON TABLE lo_heygen_webhook_events FROM PUBLIC;
REVOKE ALL ON TABLE lo_heygen_webhook_events FROM anon;
REVOKE ALL ON TABLE lo_heygen_webhook_events FROM authenticated;

REVOKE ALL ON TABLE lo_ai_creators FROM PUBLIC;
REVOKE ALL ON TABLE lo_ai_creators FROM anon;
REVOKE ALL ON TABLE lo_ai_creators FROM authenticated;

-- Restore server-side privileges used by migrations / service role.
GRANT ALL ON TABLE lo_heygen_webhook_events TO postgres;
GRANT ALL ON TABLE lo_heygen_webhook_events TO service_role;

GRANT ALL ON TABLE lo_ai_creators TO postgres;
GRANT ALL ON TABLE lo_ai_creators TO service_role;
