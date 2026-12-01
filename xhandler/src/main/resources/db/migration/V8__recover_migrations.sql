-- The hourly recovery job also resumes storage migrations whose job failed (a domain with a
-- target storage slot and no migrate job), so it is renamed from deletions.recover.
CREATE FUNCTION xhandler.pending_migrations() RETURNS TABLE(domain_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT s.domain_id FROM domain_storage s JOIN domain d ON d.id = s.domain_id AND d.status = 'active'
    WHERE s.slot = 'target' AND NOT EXISTS (
        SELECT 1 FROM job j WHERE j.name = 'domains.migrate' AND j.state IN ('waiting', 'running', 'canceling')
          AND j.domain_id = s.domain_id)
$$;

REVOKE ALL ON FUNCTION xhandler.pending_migrations() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.pending_migrations() TO xhandler_app;

UPDATE xhandler.job_schedule SET job_name = 'operations.recover' WHERE name = 'deletions-recover';
UPDATE xhandler.job SET name = 'operations.recover' WHERE name = 'deletions.recover' AND state = 'waiting';
