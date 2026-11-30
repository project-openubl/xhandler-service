-- Domains are deleted permanently, as pulpcore's (DESIGN.md §13): no exit, no retention purge,
-- no tax-audit hold or archive plan, no deletion evidence. Retention policies are a later
-- enhancement.

-- Functions that read the dropped columns go first
DROP FUNCTION xhandler.expired_documents(p_limit integer);
DROP FUNCTION xhandler.purge_documents(p_domain uuid, p_ids uuid[]);
DROP FUNCTION xhandler.domains_to_delete();
DROP FUNCTION xhandler.purge_domain(p_domain uuid, p_files integer);
DROP FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer);

DELETE FROM xhandler.job_schedule WHERE name IN ('retention-purge', 'domain-exit-deletion');

DROP TABLE xhandler.domain_deletion;

-- An exited domain is deleted like any other: its owners asked for it to go
UPDATE xhandler.domain SET status = 'deleting' WHERE status = 'exited';

ALTER TABLE xhandler.domain DROP CONSTRAINT domain_status_check;
ALTER TABLE xhandler.domain DROP CONSTRAINT domain_retention_minimum;
ALTER TABLE xhandler.domain
    DROP COLUMN retention_years,
    DROP COLUMN audit_hold,
    DROP COLUMN archive_plan,
    DROP COLUMN delete_after,
    DROP COLUMN exit_requested_at;
ALTER TABLE xhandler.domain ADD CONSTRAINT domain_status_check
    CHECK ((status = ANY (ARRAY['active'::text, 'suspended'::text, 'deleting'::text])));

-- Permissions on an active domain only (a deleting one grants none)
CREATE OR REPLACE FUNCTION xhandler.domain_permissions(p_domain uuid, p_user uuid) RETURNS text[]
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT coalesce(array_agg(DISTINCT rp.codename ORDER BY rp.codename), '{}')
    FROM domain d
    JOIN app_user u ON u.id = p_user AND u.is_active
    JOIN (SELECT ur.role_id, ur.domain_id FROM user_role ur WHERE ur.user_id = p_user
          UNION ALL
          SELECT gr.role_id, gr.domain_id FROM group_role gr JOIN group_user gu ON gu.group_id = gr.group_id
          WHERE gu.user_id = p_user) a ON a.domain_id = d.id OR a.domain_id IS NULL
    JOIN role_permission rp ON rp.role_id = a.role_id
    WHERE d.id = p_domain AND d.deleted_at IS NULL AND d.status = 'active'
$$;

-- The platform console's domain list, without the dropped lifecycle columns
CREATE FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer) RETURNS TABLE(id uuid, name text, description text, status text, created_by text, created_at timestamp with time zone, sending_paused boolean, companies bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT t.id, t.name, t.description, t.status, t.created_by, t.created_at, t.sending_paused,
           (SELECT count(*) FROM company c WHERE c.domain_id = t.id AND c.deleted_at IS NULL)
    FROM domain t
    WHERE t.deleted_at IS NULL
      AND (p_q IS NULL OR p_q = '' OR t.name ILIKE '%' || p_q || '%' OR t.description ILIKE '%' || p_q || '%'
           OR CAST(t.id AS text) LIKE lower(p_q) || '%')
    ORDER BY t.created_at DESC, t.id
    LIMIT p_limit OFFSET p_offset
$$;

-- Deletes a deleting domain for good, as pulpcore: every row of every table with a domain_id,
-- then the domain row itself. Returns the rows deleted per table (for the platform log).
CREATE FUNCTION xhandler.purge_domain(p_domain uuid) RETURNS jsonb
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $_$
DECLARE
    t record;
    n bigint;
    counts jsonb := '{}';
    pass int := 0;
    failed boolean;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM domain WHERE id = p_domain AND status = 'deleting') THEN
        RAISE EXCEPTION 'domain % is not being deleted', p_domain;
    END IF;
    LOOP
        pass := pass + 1;
        failed := false;
        FOR t IN
            SELECT c.relname FROM pg_class c JOIN pg_namespace s ON s.oid = c.relnamespace
            JOIN pg_attribute a ON a.attrelid = c.oid AND a.attname = 'domain_id' AND NOT a.attisdropped
            WHERE s.nspname = 'xhandler' AND c.relkind IN ('r', 'p') AND NOT c.relispartition
              AND c.relname <> 'domain'
            ORDER BY c.relname
        LOOP
            BEGIN
                EXECUTE format('DELETE FROM xhandler.%I WHERE domain_id = $1', t.relname) USING p_domain;
                GET DIAGNOSTICS n = ROW_COUNT;
                IF n > 0 THEN
                    counts := jsonb_set(counts, ARRAY[t.relname], to_jsonb(coalesce((counts ->> t.relname)::bigint, 0) + n));
                END IF;
            EXCEPTION WHEN foreign_key_violation THEN
                failed := true;
            END;
        END LOOP;
        EXIT WHEN NOT failed OR pass >= 10;
    END LOOP;
    IF failed THEN
        RAISE EXCEPTION 'domain % still has dependent rows after % passes', p_domain, pass;
    END IF;
    DELETE FROM domain WHERE id = p_domain;
    RETURN counts;
END
$_$;

REVOKE ALL ON FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer) TO xhandler_app;
REVOKE ALL ON FUNCTION xhandler.purge_domain(p_domain uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_domain(p_domain uuid) TO xhandler_app;
