-- The domain as pulpcore's Domain (DESIGN.md §6): no status and no soft delete (a delete is a task
-- that removes the row, failing while companies remain, as pulp's PROTECT foreign keys), storage as
-- pulp's storage_class/storage_settings with its classes FileSystem, S3 and Azure, and no migration
-- target: a migrate task copies the files and switches the storage at once.

-- Functions that read the domain's status or soft delete: a domain row that exists is live
CREATE OR REPLACE FUNCTION xhandler.adapter_token_company(p_hash text, p_kind text) RETURNS TABLE(domain_id uuid, company_id uuid, label text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT a.domain_id, a.company_id, a.label FROM adapter_token a
    WHERE a.token_hash = p_hash AND a.kind = p_kind AND a.revoked_at IS NULL
$$;

CREATE OR REPLACE FUNCTION xhandler.adapter_token_company_v2(p_hash text, p_kind text) RETURNS TABLE(domain_id uuid, company_id uuid, label text, token_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT a.domain_id, a.company_id, a.label, a.id FROM adapter_token a
    JOIN company c ON c.id = a.company_id
    WHERE a.token_hash = p_hash AND a.kind = p_kind AND a.revoked_at IS NULL AND c.deleted_at IS NULL
$$;

CREATE OR REPLACE FUNCTION xhandler.conformities_to_check(p_limit integer) RETURNS TABLE(domain_id uuid, conformity_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT c.domain_id, c.id FROM conformity c
    WHERE c.state = 'pending'
      AND c.window_ends_at > now() - interval '3 days'
      AND (c.checked_at IS NULL OR c.checked_at < now() - interval '6 hours'
           OR (c.window_ends_at < now() AND c.checked_at < now() - interval '1 hour'))
    ORDER BY c.checked_at NULLS FIRST LIMIT p_limit
$$;

CREATE OR REPLACE FUNCTION xhandler.document_health() RETURNS TABLE(exception bigint, unknown_stale bigint, past_deadline bigint, pending bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT count(*) FILTER (WHERE d.status = 'exception' AND d.updated_at > now() - interval '1 day'),
           count(*) FILTER (WHERE d.status = 'unknown' AND d.updated_at < now() - interval '1 hour'),
           count(*) FILTER (WHERE d.status IN ('pending_send', 'in_progress', 'unknown') AND d.deadline_at < now()),
           count(*) FILTER (WHERE d.status IN ('pending_send', 'in_progress', 'unknown'))
    FROM document d JOIN domain t ON t.id = d.domain_id
    WHERE d.status IN ('exception', 'unknown', 'pending_send', 'in_progress')
      AND d.sunat_env = 'production' AND d.hold_reason IS NULL AND NOT t.sending_paused
$$;

CREATE OR REPLACE FUNCTION xhandler.receptions_to_check(p_limit integer) RETURNS TABLE(domain_id uuid, reception_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT r.domain_id, r.id FROM reception r
    WHERE r.validity_state IN ('unchecked', 'unknown')
      AND (r.validity_checked_at IS NULL OR r.validity_checked_at < now() - interval '1 hour')
      AND r.created_at > now() - interval '1 year'
    ORDER BY r.validity_checked_at NULLS FIRST LIMIT p_limit
$$;

CREATE OR REPLACE FUNCTION xhandler.sire_deadlines_due(p_days integer) RETURNS TABLE(domain_id uuid, company_id uuid, ruc text, period text, due_date date)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT c.domain_id, c.id, c.ruc, k.period, k.due_date
    FROM company c
    JOIN sire_calendar k ON k.ruc_last_digit = right(c.ruc, 1)::smallint
    WHERE c.deleted_at IS NULL AND c.sunat_env = 'production'
      AND k.due_date BETWEEN current_date AND current_date + p_days
      AND NOT EXISTS (SELECT 1 FROM sire_period s WHERE s.company_id = c.id AND s.sunat_env = 'production'
                        AND s.book = 'rvie' AND s.period = k.period AND s.status = 'accepted')
$$;

CREATE OR REPLACE FUNCTION xhandler.sire_periods_to_poll(p_limit integer) RETURNS TABLE(domain_id uuid, sire_period_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT s.domain_id, s.id FROM sire_period s
    WHERE s.next_poll_at <= now()
      AND (s.status IN ('requested', 'submitted')
           OR (s.status = 'submitting' AND s.submitting_since < now() - interval '10 minutes'))
    ORDER BY s.next_poll_at LIMIT p_limit
$$;

-- The platform console's domain list keeps its shape until the console is redesigned: every
-- domain is 'active'
CREATE OR REPLACE FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer) RETURNS TABLE(id uuid, name text, description text, status text, created_by text, created_at timestamp with time zone, sending_paused boolean, companies bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT t.id, t.name, t.description, 'active'::text, t.created_by, t.created_at, t.sending_paused,
           (SELECT count(*) FROM company c WHERE c.domain_id = t.id AND c.deleted_at IS NULL)
    FROM domain t
    WHERE (p_q IS NULL OR p_q = '' OR t.name ILIKE '%' || p_q || '%' OR t.description ILIKE '%' || p_q || '%'
           OR CAST(t.id AS text) LIKE lower(p_q) || '%')
    ORDER BY t.created_at DESC, t.id
    LIMIT p_limit OFFSET p_offset
$$;

CREATE OR REPLACE FUNCTION xhandler.domain_id_by_name(p_name text) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT id FROM domain WHERE name = p_name $$;

-- The name of a domain by id (a domain's own href and pages), outside its row-level security
CREATE FUNCTION xhandler.domain_name_by_id(p_id uuid) RETURNS text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT name FROM domain WHERE id = p_id $$;
REVOKE ALL ON FUNCTION xhandler.domain_name_by_id(uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domain_name_by_id(uuid) TO xhandler_app;

CREATE OR REPLACE FUNCTION xhandler.object_domain_name(p_type text, p_id uuid) RETURNS text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.name FROM domain d WHERE d.id = CASE p_type
        WHEN 'domain' THEN p_id
        WHEN 'company' THEN (SELECT c.domain_id FROM company c WHERE c.id = p_id AND c.deleted_at IS NULL)
        WHEN 'task' THEN (SELECT j.domain_id FROM job j WHERE j.id = p_id)
    END
$$;

-- The domain list (pulp's DomainViewSet queryset): read through the app's SQL filters, outside
-- row-level security
DROP FUNCTION xhandler.visible_domains(boolean, uuid[]);
CREATE VIEW xhandler.domain_list AS
    SELECT d.id, d.name, d.description, d.labels, d.redirect_to_object_storage, d.created_at, d.updated_at FROM xhandler.domain d;
-- A view runs with its owner's rights, so the app reads every domain's row; the app scopes it by
-- view_domain (pulp's queryset scoping)
GRANT SELECT ON xhandler.domain_list TO xhandler_app;

-- Company deletions whose task is gone (domains have no recovery, as pulpcore)
DROP FUNCTION xhandler.pending_deletions();
CREATE FUNCTION xhandler.pending_deletions() RETURNS TABLE(domain_id uuid, company_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT c.domain_id, c.id FROM company c
    WHERE c.deleted_at IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM job j WHERE j.name = 'companies.delete' AND j.state IN ('waiting', 'running', 'canceling')
          AND j.args ->> 'company_id' = CAST(c.id AS text))
$$;
REVOKE ALL ON FUNCTION xhandler.pending_deletions() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.pending_deletions() TO xhandler_app;

DROP FUNCTION IF EXISTS xhandler.pending_migrations();

-- pulpcore's domain delete: refused (the task fails) while companies remain, as its PROTECT
-- foreign keys; otherwise every row of the domain and the domain itself go
DROP FUNCTION xhandler.purge_domain(uuid);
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
    IF EXISTS (SELECT 1 FROM company WHERE domain_id = p_domain AND deleted_at IS NULL) THEN
        RAISE EXCEPTION 'domain % still has companies', p_domain USING ERRCODE = 'P0029';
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
REVOKE ALL ON FUNCTION xhandler.purge_domain(uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_domain(uuid) TO xhandler_app;

-- Storage: pulp's classes; one storage per domain (no migration target)
DELETE FROM xhandler.domain_storage WHERE slot = 'target';
ALTER TABLE xhandler.domain_storage DROP CONSTRAINT domain_storage_slot_check;
ALTER TABLE xhandler.domain_storage DROP CONSTRAINT domain_storage_class_check;
ALTER TABLE xhandler.domain_storage DROP CONSTRAINT domain_storage_current_s3;
UPDATE xhandler.domain_storage SET storage_class = 'xhandler.storage.S3',
    settings = jsonb_strip_nulls(jsonb_build_object(
        'endpoint_url', settings ->> 'endpoint', 'bucket_name', settings ->> 'bucket', 'region_name', settings ->> 'region'));
ALTER TABLE xhandler.domain_storage ADD CONSTRAINT domain_storage_slot_check CHECK (slot = 'current');
ALTER TABLE xhandler.domain_storage ADD CONSTRAINT domain_storage_class_check
    CHECK (storage_class IN ('xhandler.storage.FileSystem', 'xhandler.storage.S3', 'xhandler.storage.Azure'));

CREATE OR REPLACE FUNCTION xhandler.domain_storage_of(p_domain uuid)
    RETURNS TABLE(slot text, storage_class text, settings jsonb, ciphertext bytea, wrapped_data_key bytea, master_key_id text,
                  redirect_to_object_storage boolean, updated_at timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT s.slot, s.storage_class, s.settings, s.ciphertext, s.wrapped_data_key, s.master_key_id, d.redirect_to_object_storage, s.updated_at
    FROM domain d LEFT JOIN domain_storage s ON s.domain_id = d.id
    WHERE d.id = p_domain
$$;

-- No status and no soft delete on the domain: a domain still 'deleting' is an ordinary domain again
-- (its owners delete it once more), and pending migrations are dropped with their target
UPDATE xhandler.job SET state = 'canceled', finished_at = now()
WHERE name IN ('domains.delete', 'domains.migrate') AND state IN ('waiting', 'canceling');
ALTER TABLE xhandler.domain DROP CONSTRAINT IF EXISTS domain_status_check;
ALTER TABLE xhandler.domain DROP COLUMN status;
ALTER TABLE xhandler.domain DROP COLUMN deleted_at;
