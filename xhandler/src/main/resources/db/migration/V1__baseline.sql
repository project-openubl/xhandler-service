-- Baseline of the xhandler-service schema (DESIGN.md §6, §7). Earlier migrations were squashed
-- into this one before the first deployment that must be migrated in place.
--
-- Domain isolation is enforced by PostgreSQL row-level security. The app runs every connection
-- as the non-owner role xhandler_app (DomainRlsInterceptor) and sets app.domain_id per
-- transaction (DomainAccess). A query without a domain sees no rows. Cross-domain lookups go
-- through the SECURITY DEFINER functions, which run as the owner.

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'xhandler_app') THEN
        CREATE ROLE xhandler_app NOLOGIN;
    END IF;
END
$$;
-- The connecting user must be able to SET ROLE xhandler_app
GRANT xhandler_app TO CURRENT_USER;

-- Functions come before the tables they read
SET check_function_bodies = false;

CREATE SCHEMA IF NOT EXISTS xhandler;

CREATE FUNCTION xhandler.access_token_document(p_hash text) RETURNS TABLE(domain_id uuid, document_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT domain_id, document_id FROM access_token WHERE token_hash = p_hash AND expires_at > now() $$;

CREATE FUNCTION xhandler.adapter_token_company(p_hash text, p_kind text) RETURNS TABLE(domain_id uuid, company_id uuid, label text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT a.domain_id, a.company_id, a.label FROM adapter_token a JOIN domain t ON t.id = a.domain_id
    WHERE a.token_hash = p_hash AND a.kind = p_kind AND a.revoked_at IS NULL AND t.status = 'active' AND t.deleted_at IS NULL
$$;

CREATE FUNCTION xhandler.adapter_token_company_v2(p_hash text, p_kind text) RETURNS TABLE(domain_id uuid, company_id uuid, label text, token_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT a.domain_id, a.company_id, a.label, a.id FROM adapter_token a
    JOIN domain t ON t.id = a.domain_id
    JOIN company c ON c.id = a.company_id
    WHERE a.token_hash = p_hash AND a.kind = p_kind AND a.revoked_at IS NULL AND t.status = 'active' AND t.deleted_at IS NULL
      AND c.deleted_at IS NULL
$$;

CREATE FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer) RETURNS TABLE(id uuid, name text, description text, status text, created_by text, created_at timestamp with time zone, sending_paused boolean, audit_hold boolean, archive_plan boolean, delete_after timestamp with time zone, companies bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT t.id, t.name, t.description, t.status, t.created_by, t.created_at,
           t.sending_paused, t.audit_hold, t.archive_plan, t.delete_after,
           (SELECT count(*) FROM company c WHERE c.domain_id = t.id AND c.deleted_at IS NULL)
    FROM domain t
    WHERE t.deleted_at IS NULL
      AND (p_q IS NULL OR p_q = '' OR t.name ILIKE '%' || p_q || '%' OR t.description ILIKE '%' || p_q || '%'
           OR CAST(t.id AS text) LIKE lower(p_q) || '%')
    ORDER BY t.created_at DESC, t.id
    LIMIT p_limit OFFSET p_offset
$$;

CREATE FUNCTION xhandler.all_domain_ids() RETURNS TABLE(id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT id FROM domain ORDER BY id $$;

CREATE FUNCTION xhandler.approve_pse_authorization(p_id uuid, p_by text) RETURNS uuid
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    UPDATE pse_authorization SET approved_at = now(), approved_by = p_by
    WHERE id = p_id AND approved_at IS NULL AND revoked_at IS NULL
    RETURNING domain_id
$$;

CREATE FUNCTION xhandler.backlog_stats() RETURNS TABLE(endpoint text, status text, documents bigint, needs_attention bigint, oldest timestamp with time zone, earliest_deadline timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT endpoint, status, count(*), count(*) FILTER (WHERE hold_reason = 'needs_attention'), min(created_at), min(deadline_at)
    FROM document WHERE status IN ('pending_send', 'in_progress', 'unknown')
    GROUP BY endpoint, status
$$;

CREATE FUNCTION xhandler.boletas_needing_summary(p_today date) RETURNS TABLE(domain_id uuid, company_id uuid, sunat_env text, fecha_emision date)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT DISTINCT d.domain_id, d.company_id, d.sunat_env, d.fecha_emision FROM document d
    WHERE d.origin <> 'ose_inbound' AND d.summary_document_id IS NULL
      AND (d.tipo_comprobante = '03' OR (d.tipo_comprobante IN ('07', '08') AND d.serie LIKE 'B%'))
      AND (d.fecha_emision + 5 < p_today OR d.code_class = 'route_change')
      AND (d.status = 'pending_send' OR (d.status = 'exception' AND d.code_class = 'route_change'))
      AND d.code_class IS DISTINCT FROM 'summary_failed'
      AND d.hold_reason IS DISTINCT FROM 'operator'
      AND NOT EXISTS (SELECT FROM job j WHERE j.state IN ('waiting', 'running', 'canceling')
                      AND j.reserved_resources @> ARRAY['document:' || d.id])
$$;

CREATE FUNCTION xhandler.cancel_job_any(p_job uuid) RETURNS text
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    v_state text;
BEGIN
    UPDATE job SET state = CASE WHEN state = 'waiting' THEN 'canceled' ELSE 'canceling' END,
                   finished_at = CASE WHEN state = 'waiting' THEN now() ELSE finished_at END, updated_at = now()
    WHERE id = p_job AND state IN ('waiting', 'running')
    RETURNING state INTO v_state;
    IF v_state = 'canceling' THEN
        PERFORM pg_notify('xhandler_job_cancel', p_job::text);
    END IF;
    RETURN v_state;
END
$$;

CREATE FUNCTION xhandler.cancel_domain_job(p_job uuid) RETURNS text
    LANGUAGE plpgsql
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    v_state text;
BEGIN
    UPDATE job SET state = CASE WHEN state = 'waiting' THEN 'canceled' ELSE 'canceling' END,
                   finished_at = CASE WHEN state = 'waiting' THEN now() ELSE finished_at END, updated_at = now()
    WHERE id = p_job AND state IN ('waiting', 'running')
    RETURNING state INTO v_state;
    IF v_state = 'canceling' THEN
        PERFORM pg_notify('xhandler_job_cancel', p_job::text);
    END IF;
    RETURN v_state;
END
$$;

CREATE FUNCTION xhandler.claimable_jobs(p_limit integer) RETURNS TABLE(id uuid, seq bigint)
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT id, seq FROM job WHERE state = 'waiting' AND unblocked_at IS NOT NULL
    ORDER BY priority_class, unblocked_at
    FOR UPDATE SKIP LOCKED LIMIT p_limit
$$;

CREATE FUNCTION xhandler.conformities_to_check(p_limit integer) RETURNS TABLE(domain_id uuid, conformity_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT c.domain_id, c.id FROM conformity c JOIN domain t ON t.id = c.domain_id
    WHERE c.state = 'pending' AND t.status = 'active' AND t.deleted_at IS NULL
      AND c.window_ends_at > now() - interval '3 days'
      AND (c.checked_at IS NULL OR c.checked_at < now() - interval '6 hours'
           OR (c.window_ends_at < now() AND c.checked_at < now() - interval '1 hour'))
    ORDER BY c.checked_at NULLS FIRST LIMIT p_limit
$$;

CREATE FUNCTION xhandler.current_domain() RETURNS uuid
    LANGUAGE sql STABLE
    AS $$ SELECT NULLIF(current_setting('app.domain_id', true), '')::uuid $$;

CREATE FUNCTION xhandler.delete_dead_workers(p_ttl interval) RETURNS integer
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    WITH gone AS (
        DELETE FROM worker w WHERE w.last_heartbeat < now() - p_ttl
          AND NOT EXISTS (SELECT FROM job j WHERE j.worker = w.name AND j.state IN ('running', 'canceling'))
        RETURNING 1)
    SELECT count(*)::int FROM gone
$$;

CREATE FUNCTION xhandler.dispatch_schedules() RETURNS integer
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    s record;
    v_id uuid;
    n int := 0;
BEGIN
    FOR s IN SELECT * FROM job_schedule WHERE enabled AND next_run_at <= now() FOR UPDATE SKIP LOCKED LOOP
        IF s.last_job_id IS NOT NULL AND EXISTS (
                SELECT FROM job WHERE id = s.last_job_id AND state IN ('waiting', 'running', 'canceling')) THEN
            CONTINUE;
        END IF;
        v_id := gen_random_uuid();
        INSERT INTO job (id, name, priority_class, args, reserved_resources)
        VALUES (v_id, s.job_name, s.priority_class, jsonb_build_object('schedule', s.name), ARRAY['schedule:' || s.name]);
        UPDATE job_schedule SET last_job_id = v_id, next_run_at = now() + make_interval(secs => s.interval_seconds)
        WHERE name = s.name;
        n := n + 1;
    END LOOP;
    IF n > 0 THEN
        PERFORM pg_notify('xhandler_job_wakeup', '');
    END IF;
    RETURN n;
END
$$;

CREATE FUNCTION xhandler.document_health() RETURNS TABLE(exception bigint, unknown_stale bigint, past_deadline bigint, pending bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT count(*) FILTER (WHERE d.status = 'exception' AND d.updated_at > now() - interval '1 day'),
           count(*) FILTER (WHERE d.status = 'unknown' AND d.updated_at < now() - interval '1 hour'),
           count(*) FILTER (WHERE d.status IN ('pending_send', 'in_progress', 'unknown') AND d.deadline_at < now()),
           count(*) FILTER (WHERE d.status IN ('pending_send', 'in_progress', 'unknown'))
    FROM document d JOIN domain t ON t.id = d.domain_id
    WHERE d.status IN ('exception', 'unknown', 'pending_send', 'in_progress')
      AND d.sunat_env = 'production' AND d.hold_reason IS NULL AND t.status = 'active' AND NOT t.sending_paused
$$;

CREATE FUNCTION xhandler.document_domain(p_document uuid) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT domain_id FROM document WHERE id = p_document $$;

CREATE FUNCTION xhandler.documents_at_risk(p_horizon interval) RETURNS TABLE(domain_id uuid, document_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT domain_id, id FROM document
    WHERE status IN ('pending_send', 'in_progress', 'unknown', 'exception')
      AND deadline_alerted_at IS NULL AND deadline_at < now() + p_horizon AND summary_document_id IS NULL
$$;

CREATE FUNCTION xhandler.documents_without_amounts(p_limit integer) RETURNS TABLE(domain_id uuid, document_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT domain_id, id FROM document
    WHERE amounts IS NULL AND tipo_comprobante IN ('01', '03', '07', '08')
      AND status IN ('accepted', 'accepted_with_observations', 'voiding', 'voided')
    ORDER BY created_at DESC LIMIT p_limit
$$;

CREATE FUNCTION xhandler.enqueue_platform_job(p_id uuid, p_name text, p_priority smallint, p_args jsonb, p_resources text[], p_credential_key text DEFAULT NULL::text, p_credential_slots integer DEFAULT NULL::integer) RETURNS void
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    INSERT INTO job (id, name, priority_class, args, reserved_resources, credential_key, credential_slots)
    VALUES (p_id, p_name, p_priority, p_args, p_resources, p_credential_key, p_credential_slots);
    SELECT pg_notify('xhandler_job_wakeup', '');
$$;

CREATE FUNCTION xhandler.ensure_partitions(p_day date) RETURNS void
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    y int;
    m date;
    part text;
BEGIN
    FOR y IN extract(year FROM p_day)::int - 1 .. extract(year FROM p_day)::int + 1 LOOP
        part := 'document_' || y;
        IF to_regclass('xhandler.' || part) IS NULL THEN
            EXECUTE format('CREATE TABLE xhandler.%I PARTITION OF xhandler.document FOR VALUES IN (%s)', part, y);
            EXECUTE format('ALTER TABLE xhandler.%I ENABLE ROW LEVEL SECURITY', part);
            EXECUTE format('REVOKE ALL ON xhandler.%I FROM xhandler_app', part);
        END IF;
    END LOOP;
    FOR i IN 0 .. 2 LOOP
        m := date_trunc('month', p_day)::date + make_interval(months => i);
        part := 'document_event_' || to_char(m, 'YYYYMM');
        IF to_regclass('xhandler.' || part) IS NULL THEN
            EXECUTE format('CREATE TABLE xhandler.%I PARTITION OF xhandler.document_event FOR VALUES FROM (%L) TO (%L)',
                part, m, (m + interval '1 month')::date);
            EXECUTE format('ALTER TABLE xhandler.%I ENABLE ROW LEVEL SECURITY', part);
            EXECUTE format('REVOKE ALL ON xhandler.%I FROM xhandler_app', part);
        END IF;
    END LOOP;
END
$$;

CREATE FUNCTION xhandler.expired_documents(p_limit integer) RETURNS TABLE(domain_id uuid, document_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.domain_id, d.id FROM document d JOIN domain t ON t.id = d.domain_id
    WHERE NOT t.audit_hold AND t.deleted_at IS NULL
      AND d.issue_year < extract(year FROM now() AT TIME ZONE 'America/Lima')::int - greatest(t.retention_years, 5)
      AND d.status NOT IN ('pending_send', 'in_progress', 'unknown', 'voiding')
    LIMIT p_limit
$$;

CREATE FUNCTION xhandler.expiring_certificates(p_days integer) RETURNS TABLE(domain_id uuid, company_id uuid, signing_key_id uuid, valid_until timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT k.domain_id, k.company_id, k.id, k.valid_until FROM signing_key k JOIN company c ON c.id = k.company_id
    WHERE k.status = 'active' AND c.active AND c.deleted_at IS NULL
      AND k.valid_until < now() + make_interval(days => p_days) AND k.valid_until > now() - interval '1 day'
      AND (k.expiry_notified_days IS NULL OR k.expiry_notified_days > p_days)
$$;

CREATE FUNCTION xhandler.finish_job(p_id uuid, p_worker text, p_state text, p_result jsonb, p_error jsonb) RETURNS boolean
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    v_state text := p_state;
BEGIN
    IF p_state NOT IN ('completed', 'failed', 'canceled') THEN
        RAISE EXCEPTION 'invalid final state %', p_state;
    END IF;
    UPDATE job SET state = CASE WHEN state = 'canceling' AND v_state <> 'failed' THEN 'canceled' ELSE v_state END,
                   result = p_result, error = p_error, finished_at = now(), updated_at = now()
    WHERE id = p_id AND worker = p_worker AND state IN ('running', 'canceling');
    RETURN FOUND;
END
$$;

CREATE FUNCTION xhandler.job_backlog() RETURNS TABLE(waiting bigint, oldest_seconds double precision)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT count(*), coalesce(extract(epoch FROM now() - min(unblocked_at)), 0)
    FROM job WHERE state = 'waiting' AND unblocked_at IS NOT NULL
$$;

CREATE FUNCTION xhandler.job_cancel_requested(p_id uuid) RETURNS boolean
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT EXISTS (SELECT FROM job WHERE id = p_id AND state = 'canceling') $$;

CREATE FUNCTION xhandler.job_summary(p_id uuid) RETURNS TABLE(name text, state text, seq bigint, worker text, domain_id uuid, error jsonb, unblocked_at timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT name, state, seq, worker, domain_id, error, unblocked_at FROM job WHERE id = p_id $$;

CREATE FUNCTION xhandler.job_domain(p_job uuid) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT domain_id FROM job WHERE id = p_job $$;

CREATE FUNCTION xhandler.jobs_of_dead_workers(p_ttl interval) RETURNS TABLE(id uuid, seq bigint, worker text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT j.id, j.seq, j.worker FROM job j
    WHERE j.state IN ('running', 'canceling')
      AND NOT EXISTS (SELECT FROM worker w WHERE w.name = j.worker AND w.last_heartbeat > now() - p_ttl)
$$;

CREATE FUNCTION xhandler.lease_webhook_deliveries(p_limit integer, p_lease interval) RETURNS TABLE(id uuid, domain_id uuid, attempts integer)
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    WITH due AS (
        SELECT d.id FROM webhook_delivery d
        WHERE d.status = 'pending' AND d.next_attempt_at <= now()
        ORDER BY d.next_attempt_at LIMIT p_limit FOR UPDATE SKIP LOCKED)
    UPDATE webhook_delivery w SET next_attempt_at = now() + p_lease, updated_at = now()
    FROM due WHERE w.id = due.id
    RETURNING w.id, w.domain_id, w.attempts
$$;

-- Permissions of a user on a domain: their roles and their groups' roles assigned on that domain
-- or globally (domain_id NULL), as in pulpcore's RBAC (DESIGN.md §6). Inactive users have none.
CREATE FUNCTION xhandler.domain_permissions(p_domain uuid, p_user uuid) RETURNS text[]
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
    WHERE d.id = p_domain AND d.deleted_at IS NULL AND d.status IN ('active', 'exited')
$$;

CREATE FUNCTION xhandler.migration_history() RETURNS TABLE(version text, description text, success boolean, installed_on timestamp without time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'public', 'pg_temp'
    AS $$
    SELECT version, description, success, installed_on FROM flyway_schema_history ORDER BY installed_rank
$$;

CREATE FUNCTION xhandler.pending_pse_authorizations() RETURNS TABLE(id uuid, domain_id uuid, domain_name text, company_id uuid, ruc text, razon_social text, authorized_at date, evidence_ref text, created_at timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT a.id, a.domain_id, d.name, a.company_id, c.ruc, c.razon_social, a.authorized_at, a.evidence_ref, a.created_at
    FROM pse_authorization a JOIN company c ON c.id = a.company_id JOIN domain d ON d.id = a.domain_id
    WHERE a.approved_at IS NULL AND a.revoked_at IS NULL ORDER BY a.created_at
$$;

CREATE FUNCTION xhandler.pse_authorization_evidence(p_id uuid) RETURNS TABLE(domain_id uuid, evidence_ref text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT domain_id, evidence_ref FROM pse_authorization WHERE id = p_id $$;

CREATE FUNCTION xhandler.pse_outcomes(p_from timestamp with time zone, p_to timestamp with time zone) RETURNS TABLE(accepted bigint, rejected bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT count(*) FILTER (WHERE status IN ('accepted', 'accepted_with_observations', 'voiding', 'voided')),
           count(*) FILTER (WHERE status = 'rejected')
    FROM document
    WHERE emission_mode = 'pse' AND sunat_env = 'production' AND tipo_comprobante IN ('01', '03', '07', '08', '20', '40')
      AND created_at >= p_from AND created_at < p_to
$$;

CREATE FUNCTION xhandler.public_document_status(p_ruc text, p_tipo text, p_serie text, p_numero bigint, p_fecha date, p_total numeric) RETURNS text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.status FROM document d JOIN company c ON c.id = d.company_id
    WHERE c.ruc = p_ruc AND d.tipo_comprobante = p_tipo AND d.serie = p_serie AND d.numero = p_numero
      AND d.fecha_emision = p_fecha AND d.total = p_total AND d.sunat_env = 'production' AND d.origin <> 'ose_inbound'
    ORDER BY d.created_at DESC LIMIT 1
$$;

CREATE FUNCTION xhandler.purge_deleted_drafts(p_days integer, p_limit integer) RETURNS integer
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    v_count int;
BEGIN
    IF p_days < 1 THEN
        RAISE EXCEPTION 'deleted drafts are kept at least 1 day';
    END IF;
    WITH expired AS (
        SELECT id FROM document_draft
        WHERE deleted_at IS NOT NULL AND deleted_at < now() - make_interval(days => p_days)
        ORDER BY deleted_at
        LIMIT p_limit
        FOR UPDATE SKIP LOCKED
    )
    DELETE FROM document_draft d USING expired e WHERE d.id = e.id;
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RETURN v_count;
END
$$;

CREATE FUNCTION xhandler.purge_documents(p_domain uuid, p_ids uuid[]) RETURNS SETOF text
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    v_ids uuid[];
BEGIN
    SELECT array_agg(d.id) INTO v_ids FROM document d JOIN domain t ON t.id = d.domain_id
    WHERE d.domain_id = p_domain AND d.id = ANY (p_ids) AND NOT t.audit_hold
      AND d.issue_year < extract(year FROM now() AT TIME ZONE 'America/Lima')::int - greatest(t.retention_years, 5)
      AND d.status NOT IN ('pending_send', 'in_progress', 'unknown', 'voiding');
    IF v_ids IS NULL THEN
        RETURN;
    END IF;
    CREATE TEMP TABLE IF NOT EXISTS purged_keys (key text) ON COMMIT DROP;
    TRUNCATE purged_keys;
    INSERT INTO purged_keys SELECT storage_key FROM document_file WHERE domain_id = p_domain AND document_id = ANY (v_ids);
    DELETE FROM document_file WHERE domain_id = p_domain AND document_id = ANY (v_ids);
    DELETE FROM document_event WHERE domain_id = p_domain AND document_id = ANY (v_ids);
    DELETE FROM delivery WHERE domain_id = p_domain AND document_id = ANY (v_ids);
    DELETE FROM access_token WHERE domain_id = p_domain AND document_id = ANY (v_ids);
    DELETE FROM conformity WHERE domain_id = p_domain AND document_id = ANY (v_ids);
    DELETE FROM signature_log WHERE domain_id = p_domain AND document_id = ANY (v_ids);
    DELETE FROM document WHERE domain_id = p_domain AND id = ANY (v_ids);
    RETURN QUERY SELECT DISTINCT p.key FROM purged_keys p
        WHERE NOT EXISTS (SELECT 1 FROM domain_file_refs(p_domain) r WHERE r = p.key);
END
$$;

CREATE FUNCTION xhandler.purge_idempotency_keys(p_age interval) RETURNS integer
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    WITH gone AS (DELETE FROM idempotency_key WHERE created_at < now() - p_age RETURNING 1)
    SELECT count(*)::int FROM gone
$$;

CREATE FUNCTION xhandler.purge_jobs(p_age interval) RETURNS integer
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    WITH gone AS (
        DELETE FROM job WHERE state IN ('completed', 'failed', 'canceled') AND finished_at < now() - p_age RETURNING 1)
    SELECT count(*)::int FROM gone
$$;

CREATE FUNCTION xhandler.purge_domain(p_domain uuid, p_files integer) RETURNS jsonb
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
    IF NOT EXISTS (SELECT 1 FROM domain WHERE id = p_domain AND delete_after IS NOT NULL AND delete_after < now()
                   AND NOT audit_hold AND NOT archive_plan AND deleted_at IS NULL) THEN
        RAISE EXCEPTION 'domain % is not due for deletion', p_domain;
    END IF;
    LOOP
        pass := pass + 1;
        failed := false;
        FOR t IN
            SELECT c.relname FROM pg_class c JOIN pg_namespace s ON s.oid = c.relnamespace
            JOIN pg_attribute a ON a.attrelid = c.oid AND a.attname = 'domain_id' AND NOT a.attisdropped
            WHERE s.nspname = 'xhandler' AND c.relkind IN ('r', 'p') AND NOT c.relispartition
              AND c.relname NOT IN ('domain', 'domain_deletion')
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
    UPDATE domain SET deleted_at = now(), status = 'exited', name = 'deleted-' || p_domain, description = NULL, notification_email = NULL, updated_at = now()
    WHERE id = p_domain;
    INSERT INTO domain_deletion (domain_id, deleted_at, counts, files_deleted) VALUES (p_domain, now(), counts, p_files);
    RETURN counts;
END
$_$;

CREATE FUNCTION xhandler.queue_stats() RETURNS TABLE(priority_class smallint, waiting bigint, unblocked bigint, running bigint, oldest_unblocked timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT priority_class,
           count(*) FILTER (WHERE state = 'waiting'),
           count(*) FILTER (WHERE state = 'waiting' AND unblocked_at IS NOT NULL),
           count(*) FILTER (WHERE state IN ('running', 'canceling')),
           min(unblocked_at) FILTER (WHERE state = 'waiting')
    FROM job WHERE state IN ('waiting', 'running', 'canceling') GROUP BY priority_class
$$;

CREATE FUNCTION xhandler.recent_failed_verifications(p_ruc text, p_window interval) RETURNS bigint
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT count(*) FROM ruc_verification_failure WHERE ruc = p_ruc AND at > now() - p_window
$$;

CREATE FUNCTION xhandler.receptions_to_check(p_limit integer) RETURNS TABLE(domain_id uuid, reception_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT r.domain_id, r.id FROM reception r JOIN domain t ON t.id = r.domain_id
    WHERE r.validity_state IN ('unchecked', 'unknown') AND t.status = 'active' AND t.deleted_at IS NULL
      AND (r.validity_checked_at IS NULL OR r.validity_checked_at < now() - interval '1 hour')
      AND r.created_at > now() - interval '1 year'
    ORDER BY r.validity_checked_at NULLS FIRST LIMIT p_limit
$$;

CREATE FUNCTION xhandler.receptions_without_amounts(p_limit integer) RETURNS TABLE(domain_id uuid, reception_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT domain_id, id FROM reception WHERE amounts IS NULL ORDER BY created_at DESC LIMIT p_limit
$$;

CREATE FUNCTION xhandler.reconcile(p_lease interval, p_slots jsonb) RETURNS integer
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    e record;
    d record;
    v_free int;
    v_job uuid;
    v_resources text[];
    v_key text;
    n int := 0;
BEGIN
    INSERT INTO sunat_endpoint (id)
    SELECT DISTINCT endpoint FROM document
    WHERE status IN ('pending_send', 'in_progress', 'unknown') AND next_attempt_at IS NOT NULL
    ON CONFLICT DO NOTHING;

    FOR e IN SELECT s.id, s.breaker_state, s.concurrency_cap FROM sunat_endpoint s
             WHERE NOT s.paused AND (s.breaker_state <> 'open' OR s.breaker_until <= now())
               AND EXISTS (SELECT FROM document doc
                           WHERE doc.endpoint = s.id AND doc.status IN ('pending_send', 'in_progress', 'unknown')
                             AND doc.next_attempt_at <= now())
    LOOP
        v_free := CASE WHEN e.breaker_state = 'closed' THEN e.concurrency_cap ELSE 1 END
                  - (SELECT count(*) FROM job WHERE endpoint = e.id AND state IN ('waiting', 'running', 'canceling'));
        CONTINUE WHEN v_free <= 0;
        FOR d IN
            SELECT doc.id, doc.issue_year, doc.domain_id, doc.sunat_env, doc.credential_id
            FROM document doc
            JOIN company c ON c.id = doc.company_id
            JOIN domain t ON t.id = doc.domain_id
            WHERE doc.endpoint = e.id
              AND doc.status IN ('pending_send', 'in_progress', 'unknown')
              AND doc.next_attempt_at <= now()
              AND doc.hold_reason IS DISTINCT FROM 'operator'
              AND doc.summary_document_id IS NULL
              AND NOT c.sending_paused AND NOT t.sending_paused
              AND NOT EXISTS (SELECT FROM job j WHERE j.state IN ('waiting', 'running', 'canceling')
                              AND j.reserved_resources @> ARRAY['document:' || doc.id])
            ORDER BY doc.deadline_at
            LIMIT v_free
            FOR UPDATE OF doc SKIP LOCKED
        LOOP
            UPDATE document SET next_attempt_at = now() + p_lease, updated_at = now()
            WHERE id = d.id AND issue_year = d.issue_year;
            v_job := gen_random_uuid();
            SELECT ARRAY['document:' || d.id] || coalesce(array_agg('document:' || o.id ORDER BY o.id), '{}')
            INTO v_resources FROM document o WHERE o.voided_by_document_id = d.id AND o.status = 'voiding';
            v_key := CASE WHEN d.credential_id IS NOT NULL THEN 'credential:' || d.credential_id ELSE 'shared:' || d.sunat_env END;
            INSERT INTO job (id, domain_id, name, priority_class, reserved_resources, credential_key, credential_slots, endpoint, args)
            VALUES (v_job, d.domain_id, 'document.attempt', 2, v_resources, v_key,
                    coalesce((p_slots ->> d.sunat_env)::int, 1), e.id, jsonb_build_object('document_id', d.id));
            n := n + 1;
        END LOOP;
    END LOOP;
    IF n > 0 THEN
        PERFORM pg_notify('xhandler_job_wakeup', '');
    END IF;
    RETURN n;
END
$$;

CREATE FUNCTION xhandler.record_failed_verification(p_ruc text) RETURNS void
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    DELETE FROM ruc_verification_failure WHERE at < now() - interval '1 day';
    INSERT INTO ruc_verification_failure (ruc) VALUES (p_ruc);
$$;

CREATE FUNCTION xhandler.recover_job(p_id uuid) RETURNS boolean
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
BEGIN
    UPDATE job SET state = 'failed', finished_at = now(), updated_at = now(),
                   error = jsonb_build_object('kind', 'worker_lost', 'message', 'the worker running this job stopped')
    WHERE id = p_id AND state IN ('running', 'canceling');
    IF NOT FOUND THEN
        RETURN false;
    END IF;
    WITH moved AS (
        UPDATE document SET status = 'unknown', attempt_job_id = NULL, updated_at = now()
        WHERE attempt_job_id = p_id AND status = 'pending_send' AND send_started_at IS NOT NULL
        RETURNING id, domain_id)
    INSERT INTO document_event (id, at, domain_id, document_id, status, message, actor)
    SELECT gen_random_uuid(), now(), domain_id, id, 'unknown', 'worker lost during a send', 'platform:recovery' FROM moved;
    UPDATE document SET attempt_job_id = NULL WHERE attempt_job_id = p_id;
    RETURN true;
END
$$;

CREATE FUNCTION xhandler.requeue_stuck_documents() RETURNS integer
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    WITH stuck AS (
        UPDATE document SET next_attempt_at = now(), updated_at = now()
        WHERE status IN ('pending_send', 'in_progress', 'unknown') AND next_attempt_at IS NULL
          AND hold_reason IS DISTINCT FROM 'operator' AND summary_document_id IS NULL
          AND code_class IS DISTINCT FROM 'route_change'
        RETURNING 1)
    SELECT count(*)::int FROM stuck
$$;

CREATE FUNCTION xhandler.rewrap_platform_key(p_id uuid, p_key_ref text) RETURNS void
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ UPDATE platform_key SET key_ref = p_key_ref WHERE id = p_id $$;

CREATE FUNCTION xhandler.running_jobs() RETURNS TABLE(id uuid, seq bigint, worker text)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT id, seq, worker FROM job WHERE state IN ('running', 'canceling') $$;

CREATE FUNCTION xhandler.sire_deadlines_due(p_days integer) RETURNS TABLE(domain_id uuid, company_id uuid, ruc text, period text, due_date date)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT c.domain_id, c.id, c.ruc, k.period, k.due_date
    FROM company c
    JOIN domain t ON t.id = c.domain_id AND t.status = 'active' AND t.deleted_at IS NULL
    JOIN sire_calendar k ON k.ruc_last_digit = right(c.ruc, 1)::smallint
    WHERE c.deleted_at IS NULL AND c.sunat_env = 'production'
      AND k.due_date BETWEEN current_date AND current_date + p_days
      AND NOT EXISTS (SELECT 1 FROM sire_period s WHERE s.company_id = c.id AND s.sunat_env = 'production'
                        AND s.book = 'rvie' AND s.period = k.period AND s.status = 'accepted')
$$;

CREATE FUNCTION xhandler.sire_periods_to_poll(p_limit integer) RETURNS TABLE(domain_id uuid, sire_period_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT s.domain_id, s.id FROM sire_period s JOIN domain t ON t.id = s.domain_id
    WHERE t.status = 'active' AND t.deleted_at IS NULL AND s.next_poll_at <= now()
      AND (s.status IN ('requested', 'submitted')
           OR (s.status = 'submitting' AND s.submitting_since < now() - interval '10 minutes'))
    ORDER BY s.next_poll_at LIMIT p_limit
$$;

CREATE FUNCTION xhandler.start_job(p_id uuid, p_worker text) RETURNS TABLE(domain_id uuid, name text, attempt integer, args jsonb, correlation_id text)
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    UPDATE job SET state = 'running', worker = p_worker, started_at = now(), attempt = attempt + 1, updated_at = now()
    WHERE id = p_id AND state = 'waiting' AND unblocked_at IS NOT NULL
    RETURNING domain_id, name, attempt, args, correlation_id
$$;

CREATE FUNCTION xhandler.domain_file_refs(p_domain uuid) RETURNS SETOF text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT storage_key FROM document_file WHERE domain_id = p_domain
    UNION SELECT xml_ref FROM reception WHERE domain_id = p_domain
    UNION SELECT pdf_ref FROM reception WHERE domain_id = p_domain AND pdf_ref IS NOT NULL
    UNION SELECT cdr_ref FROM reception WHERE domain_id = p_domain AND cdr_ref IS NOT NULL
    UNION SELECT file_ref FROM report WHERE domain_id = p_domain AND file_ref IS NOT NULL
    UNION SELECT proposal_ref FROM sire_period WHERE domain_id = p_domain AND proposal_ref IS NOT NULL
    UNION SELECT replacement_ref FROM sire_period WHERE domain_id = p_domain AND replacement_ref IS NOT NULL
    UNION SELECT evidence_ref FROM pse_authorization WHERE domain_id = p_domain AND evidence_ref IS NOT NULL
    UNION SELECT logo_ref FROM company WHERE domain_id = p_domain AND logo_ref IS NOT NULL
    UNION SELECT part->>'ref' FROM domain_export, jsonb_array_elements(parts) part WHERE domain_id = p_domain
$$;

-- Resolves the name in a request path before row-level security is set (DESIGN.md §6)
CREATE FUNCTION xhandler.domain_id_by_name(p_name text) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT id FROM domain WHERE name = p_name AND deleted_at IS NULL $$;

-- The name of a domain for role assignments, which are global (DESIGN.md §6)
CREATE FUNCTION xhandler.domain_name(p_domain uuid) RETURNS text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT name FROM domain WHERE id = p_domain $$;

-- Active domains where the user holds an assignment (directly or through a group), every active
-- domain when they hold a global one, with their permissions on each (DESIGN.md §6)
CREATE FUNCTION xhandler.domains_of(p_user uuid) RETURNS TABLE(id uuid, name text, description text, permissions text[])
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.id, d.name, d.description, array_agg(DISTINCT rp.codename ORDER BY rp.codename)
    FROM app_user u
    JOIN (SELECT ur.role_id, ur.domain_id FROM user_role ur WHERE ur.user_id = p_user
          UNION ALL
          SELECT gr.role_id, gr.domain_id FROM group_role gr JOIN group_user gu ON gu.group_id = gr.group_id
          WHERE gu.user_id = p_user) a ON true
    JOIN domain d ON a.domain_id = d.id OR a.domain_id IS NULL
    JOIN role_permission rp ON rp.role_id = a.role_id
    WHERE u.id = p_user AND u.is_active AND d.deleted_at IS NULL AND d.status = 'active'
    GROUP BY d.id, d.name, d.description, d.created_at
    ORDER BY d.created_at, d.id
$$;

CREATE FUNCTION xhandler.domains_to_delete() RETURNS TABLE(domain_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT id FROM domain
    WHERE delete_after IS NOT NULL AND delete_after < now() AND NOT audit_hold AND NOT archive_plan AND deleted_at IS NULL
$$;

CREATE FUNCTION xhandler.domains_waiting_on(p_endpoint text) RETURNS TABLE(domain_id uuid, documents bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT domain_id, count(*) FROM document
    WHERE endpoint = p_endpoint AND status IN ('pending_send', 'in_progress', 'unknown')
    GROUP BY domain_id
$$;

CREATE FUNCTION xhandler.unblock_jobs() RETURNS integer
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    taken  text[];
    slots  jsonb;
    j      record;
    used   int;
    marked int := 0;
BEGIN
    SELECT coalesce(array_agg(r), '{}') INTO taken
    FROM job, unnest(reserved_resources) r WHERE state IN ('running', 'canceling');
    SELECT coalesce(jsonb_object_agg(credential_key, n), '{}') INTO slots FROM (
        SELECT credential_key, count(*) n FROM job
        WHERE credential_key IS NOT NULL
          AND (state IN ('running', 'canceling') OR (state = 'waiting' AND unblocked_at IS NOT NULL))
        GROUP BY credential_key) s;

    FOR j IN SELECT id, reserved_resources, credential_key, credential_slots, unblocked_at
             FROM job WHERE state = 'waiting' AND run_at <= now() ORDER BY seq
    LOOP
        IF j.unblocked_at IS NOT NULL THEN
            taken := taken || j.reserved_resources;
            CONTINUE;
        END IF;
        IF j.reserved_resources && taken THEN
            taken := taken || j.reserved_resources;
            CONTINUE;
        END IF;
        IF j.credential_key IS NOT NULL AND j.credential_slots IS NOT NULL THEN
            used := coalesce((slots ->> j.credential_key)::int, 0);
            IF used >= j.credential_slots THEN
                taken := taken || j.reserved_resources;
                CONTINUE;
            END IF;
            slots := slots || jsonb_build_object(j.credential_key, used + 1);
        END IF;
        UPDATE job SET unblocked_at = now(), updated_at = now() WHERE id = j.id;
        taken := taken || j.reserved_resources;
        marked := marked + 1;
    END LOOP;
    RETURN marked;
END
$$;

CREATE FUNCTION xhandler.update_breakers(p_min_calls integer, p_base_open interval, p_max_open interval) RETURNS void
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    e record;
    v_total int;
    v_bad int;
    v_last boolean;
BEGIN
    FOR e IN SELECT * FROM sunat_endpoint s
             WHERE s.breaker_state <> 'closed'
                OR EXISTS (SELECT FROM sunat_call c WHERE c.endpoint = s.id AND c.at > now() - interval '30 seconds')
             FOR UPDATE
    LOOP
        IF e.breaker_state = 'closed' THEN
            SELECT count(*), count(*) FILTER (WHERE NOT healthy) INTO v_total, v_bad
            FROM sunat_call WHERE endpoint = e.id AND at > now() - interval '30 seconds';
            IF v_total >= p_min_calls AND v_bad * 2 > v_total THEN
                UPDATE sunat_endpoint SET breaker_state = 'open', open_count = 1,
                    breaker_until = now() + p_base_open, updated_at = now() WHERE id = e.id;
            END IF;
        ELSIF e.breaker_state = 'open' THEN
            IF e.breaker_until <= now() THEN
                UPDATE sunat_endpoint SET breaker_state = 'half_open', half_open_at = now(), updated_at = now() WHERE id = e.id;
            END IF;
        ELSE
            SELECT healthy INTO v_last FROM sunat_call
            WHERE endpoint = e.id AND started_at >= e.half_open_at ORDER BY at DESC LIMIT 1;
            IF v_last IS TRUE THEN
                UPDATE sunat_endpoint SET breaker_state = 'closed', open_count = 0, breaker_until = NULL, half_open_at = NULL,
                    updated_at = now() WHERE id = e.id;
            ELSIF v_last IS FALSE THEN
                UPDATE sunat_endpoint SET breaker_state = 'open', open_count = e.open_count + 1, half_open_at = NULL,
                    breaker_until = now() + least(p_max_open, p_base_open * power(2, e.open_count)), updated_at = now()
                WHERE id = e.id;
            END IF;
        END IF;
    END LOOP;
    DELETE FROM sunat_call WHERE at < now() - interval '1 hour';
END
$$;

CREATE TABLE xhandler.access_token (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    document_id uuid NOT NULL,
    token_hash text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL
);

CREATE TABLE xhandler.adapter_token (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    kind text NOT NULL,
    token_hash text NOT NULL,
    label text NOT NULL,
    created_by text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    revoked_at timestamp with time zone,
    CONSTRAINT adapter_token_kind_check CHECK ((kind = 'nubefact'::text))
);

CREATE TABLE xhandler.catalog_entry (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    kind text NOT NULL,
    key text NOT NULL,
    data jsonb NOT NULL,
    device_id text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT catalog_entry_kind_check CHECK ((kind = ANY (ARRAY['customer'::text, 'product'::text, 'vehicle'::text, 'driver'::text, 'address'::text])))
);

CREATE TABLE xhandler.company (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    ruc character(11) NOT NULL,
    razon_social text NOT NULL,
    nombre_comercial text,
    sunat_env text DEFAULT 'fake'::text NOT NULL,
    emission_mode text DEFAULT 'software'::text NOT NULL,
    ruc_verified_at timestamp with time zone,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    sending_paused boolean DEFAULT false NOT NULL,
    delivered_on_emit_default boolean DEFAULT false NOT NULL,
    email text,
    pdf_format text DEFAULT 'a4'::text NOT NULL,
    pdf_options jsonb DEFAULT '{}'::jsonb NOT NULL,
    logo_ref text,
    direccion text,
    email_on_accept boolean DEFAULT false NOT NULL,
    email_subject text,
    email_body text,
    lookup_provider text,
    libro_reclamaciones_url text,
    CONSTRAINT company_emission_mode_check CHECK ((emission_mode = ANY (ARRAY['software'::text, 'pse'::text]))),
    CONSTRAINT company_pdf_format_check CHECK ((pdf_format = ANY (ARRAY['a4'::text, 'ticket80'::text, 'ticket58'::text]))),
    CONSTRAINT company_ruc_check CHECK ((ruc ~ '^[0-9]{11}$'::text)),
    CONSTRAINT company_sunat_env_check CHECK ((sunat_env = ANY (ARRAY['beta'::text, 'production'::text, 'fake'::text])))
);

CREATE TABLE xhandler.conformity (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    document_id uuid NOT NULL,
    buyer_ruc text,
    accepted_at timestamp with time zone NOT NULL,
    window_ends_at timestamp with time zone NOT NULL,
    state text DEFAULT 'pending'::text NOT NULL,
    checked_at timestamp with time zone,
    check_detail text,
    reminded_at timestamp with time zone,
    resolved_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT conformity_state_check CHECK ((state = ANY (ARRAY['pending'::text, 'agreed'::text, 'objected'::text, 'silent_agreement'::text, 'closed'::text])))
);

CREATE TABLE xhandler.credential (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    kind text NOT NULL,
    label text NOT NULL,
    ciphertext bytea NOT NULL,
    wrapped_data_key bytea NOT NULL,
    master_key_id text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT credential_kind_check CHECK ((kind = ANY (ARRAY['sol'::text, 'gre'::text, 'sire'::text, 'validity'::text, 'smtp'::text, 'lookup'::text])))
);

CREATE TABLE xhandler.daily_counter (
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    sunat_env text NOT NULL,
    kind text NOT NULL,
    day date NOT NULL,
    next_number integer DEFAULT 1 NOT NULL,
    CONSTRAINT daily_counter_kind_check CHECK ((kind = ANY (ARRAY['RC'::text, 'RA'::text, 'RR'::text])))
);

CREATE TABLE xhandler.delivery (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    document_id uuid NOT NULL,
    channel text NOT NULL,
    recipient text,
    at timestamp with time zone DEFAULT now() NOT NULL,
    result text NOT NULL,
    detail text,
    CONSTRAINT delivery_channel_check CHECK ((channel = ANY (ARRAY['email'::text, 'portal'::text])))
);

CREATE TABLE xhandler.document (
    id uuid NOT NULL,
    issue_year smallint NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    sunat_env text NOT NULL,
    origin text DEFAULT 'api'::text NOT NULL,
    kind text NOT NULL,
    tipo_comprobante text NOT NULL,
    serie text NOT NULL,
    numero bigint NOT NULL,
    fecha_emision date NOT NULL,
    deadline_at timestamp with time zone NOT NULL,
    customer_tipo text,
    customer_numero text,
    customer_nombre text,
    moneda text,
    tipo_cambio numeric(12,6),
    total numeric(14,2),
    status text NOT NULL,
    status_before_voiding text,
    sunat_code integer,
    sunat_description text,
    sunat_notes jsonb,
    code_class text,
    ticket text,
    digest_value text,
    endpoint text NOT NULL,
    credential_id uuid,
    affected_document_id uuid,
    voided_by_document_id uuid,
    summary_document_id uuid,
    hold_reason text,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone,
    attempt_job_id uuid,
    send_started_at timestamp with time zone,
    first_sent_at timestamp with time zone,
    cdr_received_at timestamp with time zone,
    reversal_communicated_at timestamp with time zone,
    last_outcome text,
    same_outcome_count integer DEFAULT 0 NOT NULL,
    progress_at timestamp with time zone DEFAULT now() NOT NULL,
    delivered_at timestamp with time zone,
    delivered_source text,
    labels jsonb DEFAULT '{}'::jsonb NOT NULL,
    device_id text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deadline_alerted_at timestamp with time zone,
    void_reason text,
    emission_mode text DEFAULT 'software'::text NOT NULL,
    amounts jsonb,
    payment_terms text,
    CONSTRAINT document_delivered_source_check CHECK ((delivered_source = ANY (ARRAY['service'::text, 'client'::text]))),
    CONSTRAINT document_emission_mode_check CHECK ((emission_mode = ANY (ARRAY['software'::text, 'pse'::text]))),
    CONSTRAINT document_hold_reason_check CHECK ((hold_reason = ANY (ARRAY['needs_attention'::text, 'operator'::text]))),
    CONSTRAINT document_origin_check CHECK ((origin = ANY (ARRAY['api'::text, 'adapter'::text, 'reception'::text, 'summary'::text]))),
    CONSTRAINT document_payment_terms_check CHECK ((payment_terms = ANY (ARRAY['contado'::text, 'credito'::text]))),
    CONSTRAINT document_status_check CHECK ((status = ANY (ARRAY['draft'::text, 'pending_send'::text, 'in_progress'::text, 'accepted'::text, 'accepted_with_observations'::text, 'rejected'::text, 'exception'::text, 'unknown'::text, 'voiding'::text, 'voided'::text]))),
    CONSTRAINT document_sunat_env_check CHECK ((sunat_env = ANY (ARRAY['beta'::text, 'production'::text, 'fake'::text])))
)
PARTITION BY LIST (issue_year);

CREATE TABLE xhandler.document_default (
    id uuid CONSTRAINT document_id_not_null NOT NULL,
    issue_year smallint CONSTRAINT document_issue_year_not_null NOT NULL,
    domain_id uuid CONSTRAINT document_domain_id_not_null NOT NULL,
    company_id uuid CONSTRAINT document_company_id_not_null NOT NULL,
    sunat_env text CONSTRAINT document_sunat_env_not_null NOT NULL,
    origin text DEFAULT 'api'::text CONSTRAINT document_origin_not_null NOT NULL,
    kind text CONSTRAINT document_kind_not_null NOT NULL,
    tipo_comprobante text CONSTRAINT document_tipo_comprobante_not_null NOT NULL,
    serie text CONSTRAINT document_serie_not_null NOT NULL,
    numero bigint CONSTRAINT document_numero_not_null NOT NULL,
    fecha_emision date CONSTRAINT document_fecha_emision_not_null NOT NULL,
    deadline_at timestamp with time zone CONSTRAINT document_deadline_at_not_null NOT NULL,
    customer_tipo text,
    customer_numero text,
    customer_nombre text,
    moneda text,
    tipo_cambio numeric(12,6),
    total numeric(14,2),
    status text CONSTRAINT document_status_not_null NOT NULL,
    status_before_voiding text,
    sunat_code integer,
    sunat_description text,
    sunat_notes jsonb,
    code_class text,
    ticket text,
    digest_value text,
    endpoint text CONSTRAINT document_endpoint_not_null NOT NULL,
    credential_id uuid,
    affected_document_id uuid,
    voided_by_document_id uuid,
    summary_document_id uuid,
    hold_reason text,
    attempts integer DEFAULT 0 CONSTRAINT document_attempts_not_null NOT NULL,
    next_attempt_at timestamp with time zone,
    attempt_job_id uuid,
    send_started_at timestamp with time zone,
    first_sent_at timestamp with time zone,
    cdr_received_at timestamp with time zone,
    reversal_communicated_at timestamp with time zone,
    last_outcome text,
    same_outcome_count integer DEFAULT 0 CONSTRAINT document_same_outcome_count_not_null NOT NULL,
    progress_at timestamp with time zone DEFAULT now() CONSTRAINT document_progress_at_not_null NOT NULL,
    delivered_at timestamp with time zone,
    delivered_source text,
    labels jsonb DEFAULT '{}'::jsonb CONSTRAINT document_labels_not_null NOT NULL,
    device_id text,
    created_at timestamp with time zone DEFAULT now() CONSTRAINT document_created_at_not_null NOT NULL,
    updated_at timestamp with time zone DEFAULT now() CONSTRAINT document_updated_at_not_null NOT NULL,
    deadline_alerted_at timestamp with time zone,
    void_reason text,
    emission_mode text DEFAULT 'software'::text CONSTRAINT document_emission_mode_not_null NOT NULL,
    amounts jsonb,
    payment_terms text,
    CONSTRAINT document_delivered_source_check CHECK ((delivered_source = ANY (ARRAY['service'::text, 'client'::text]))),
    CONSTRAINT document_emission_mode_check CHECK ((emission_mode = ANY (ARRAY['software'::text, 'pse'::text]))),
    CONSTRAINT document_hold_reason_check CHECK ((hold_reason = ANY (ARRAY['needs_attention'::text, 'operator'::text]))),
    CONSTRAINT document_origin_check CHECK ((origin = ANY (ARRAY['api'::text, 'adapter'::text, 'reception'::text, 'summary'::text]))),
    CONSTRAINT document_payment_terms_check CHECK ((payment_terms = ANY (ARRAY['contado'::text, 'credito'::text]))),
    CONSTRAINT document_status_check CHECK ((status = ANY (ARRAY['draft'::text, 'pending_send'::text, 'in_progress'::text, 'accepted'::text, 'accepted_with_observations'::text, 'rejected'::text, 'exception'::text, 'unknown'::text, 'voiding'::text, 'voided'::text]))),
    CONSTRAINT document_sunat_env_check CHECK ((sunat_env = ANY (ARRAY['beta'::text, 'production'::text, 'fake'::text])))
);

CREATE TABLE xhandler.document_draft (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    kind text NOT NULL,
    tipo_comprobante text NOT NULL,
    serie text,
    spec jsonb NOT NULL,
    labels jsonb DEFAULT '{}'::jsonb NOT NULL,
    status text DEFAULT 'draft'::text NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    document_id uuid,
    created_by text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT document_draft_check CHECK (((status = 'issued'::text) = (document_id IS NOT NULL))),
    CONSTRAINT document_draft_status_check CHECK ((status = ANY (ARRAY['draft'::text, 'issued'::text])))
);

CREATE TABLE xhandler.document_event (
    id uuid NOT NULL,
    at timestamp with time zone DEFAULT now() NOT NULL,
    domain_id uuid NOT NULL,
    document_id uuid NOT NULL,
    status text NOT NULL,
    code integer,
    message text,
    actor text NOT NULL,
    correlation_id text
)
PARTITION BY RANGE (at);

CREATE TABLE xhandler.document_event_default (
    id uuid CONSTRAINT document_event_id_not_null NOT NULL,
    at timestamp with time zone DEFAULT now() CONSTRAINT document_event_at_not_null NOT NULL,
    domain_id uuid CONSTRAINT document_event_domain_id_not_null NOT NULL,
    document_id uuid CONSTRAINT document_event_document_id_not_null NOT NULL,
    status text CONSTRAINT document_event_status_not_null NOT NULL,
    code integer,
    message text,
    actor text CONSTRAINT document_event_actor_not_null NOT NULL,
    correlation_id text
);

CREATE TABLE xhandler.document_file (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    document_id uuid NOT NULL,
    kind text NOT NULL,
    storage_key text NOT NULL,
    sha256 text NOT NULL,
    size bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT document_file_kind_check CHECK ((kind = ANY (ARRAY['xml_signed'::text, 'cdr_zip'::text, 'pdf'::text, 'input'::text, 'enriched'::text])))
);

CREATE TABLE xhandler.email_suppression (
    domain_id uuid NOT NULL,
    address text NOT NULL,
    reason text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.endpoint_alert (
    endpoint text NOT NULL,
    state text NOT NULL,
    at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.exchange_rate (
    day date NOT NULL,
    compra numeric(10,4) NOT NULL,
    venta numeric(10,4) NOT NULL,
    source text NOT NULL,
    fetched_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.idempotency_key (
    domain_id uuid NOT NULL,
    key text NOT NULL,
    request_hash text NOT NULL,
    status_code integer,
    response jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    completed_at timestamp with time zone,
    claim uuid,
    CONSTRAINT idempotency_key_key_check CHECK (((length(key) >= 1) AND (length(key) <= 255)))
);

CREATE TABLE xhandler.job (
    id uuid NOT NULL,
    seq bigint NOT NULL,
    domain_id uuid,
    name text NOT NULL,
    state text DEFAULT 'waiting'::text NOT NULL,
    priority_class smallint DEFAULT 2 NOT NULL,
    run_at timestamp with time zone DEFAULT now() NOT NULL,
    unblocked_at timestamp with time zone,
    reserved_resources text[] DEFAULT '{}'::text[] NOT NULL,
    credential_key text,
    credential_slots integer,
    endpoint text,
    attempt integer DEFAULT 0 NOT NULL,
    args jsonb DEFAULT '{}'::jsonb NOT NULL,
    result jsonb,
    error jsonb,
    worker text,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    correlation_id text,
    created_resources jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT job_credential_slots_check CHECK (((credential_slots IS NULL) OR (credential_slots >= 1))),
    CONSTRAINT job_priority_class_check CHECK (((priority_class >= 1) AND (priority_class <= 4))),
    CONSTRAINT job_state_check CHECK ((state = ANY (ARRAY['waiting'::text, 'running'::text, 'completed'::text, 'failed'::text, 'canceling'::text, 'canceled'::text])))
);

CREATE TABLE xhandler.job_schedule (
    name text NOT NULL,
    job_name text NOT NULL,
    interval_seconds integer NOT NULL,
    priority_class smallint DEFAULT 4 NOT NULL,
    next_run_at timestamp with time zone DEFAULT now() NOT NULL,
    last_job_id uuid,
    enabled boolean DEFAULT true NOT NULL,
    CONSTRAINT job_schedule_interval_seconds_check CHECK ((interval_seconds > 0))
);

CREATE SEQUENCE xhandler.job_seq_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE xhandler.job_seq_seq OWNED BY xhandler.job.seq;

CREATE TABLE xhandler.notification (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    kind text NOT NULL,
    title text NOT NULL,
    body text NOT NULL,
    document_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    read_at timestamp with time zone
);

CREATE TABLE xhandler.notification_preference (
    domain_id uuid NOT NULL,
    kind text NOT NULL,
    email boolean DEFAULT true NOT NULL,
    in_app boolean DEFAULT true NOT NULL
);

CREATE TABLE xhandler.ops_snapshot (
    name text NOT NULL,
    value double precision NOT NULL,
    at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.platform_credential (
    id uuid NOT NULL,
    purpose text NOT NULL,
    label text NOT NULL,
    ciphertext bytea NOT NULL,
    wrapped_data_key bytea NOT NULL,
    master_key_id text NOT NULL,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT platform_credential_purpose_check CHECK ((purpose = ANY (ARRAY['pse_sol'::text, 'validity'::text])))
);

CREATE TABLE xhandler.platform_key (
    id uuid NOT NULL,
    purpose text NOT NULL,
    key_ref text NOT NULL,
    certificate bytea NOT NULL,
    subject text NOT NULL,
    ruc text,
    valid_from timestamp with time zone NOT NULL,
    valid_until timestamp with time zone NOT NULL,
    status text DEFAULT 'active'::text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT platform_key_purpose_check CHECK ((purpose = 'pse'::text)),
    CONSTRAINT platform_key_status_check CHECK ((status = ANY (ARRAY['active'::text, 'replaced'::text])))
);

CREATE TABLE xhandler.pse_authorization (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    authorized_at date NOT NULL,
    evidence_ref text,
    registered_by text NOT NULL,
    revoked_at timestamp with time zone,
    revoked_by text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    approved_at timestamp with time zone,
    approved_by text
);

CREATE TABLE xhandler.pse_report (
    period text NOT NULL,
    accepted bigint NOT NULL,
    rejected bigint NOT NULL,
    rate numeric(6,4) NOT NULL,
    computed_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.reception (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    supplier_ruc text NOT NULL,
    supplier_name text,
    tipo_comprobante text NOT NULL,
    serie text NOT NULL,
    numero bigint NOT NULL,
    fecha_emision date,
    moneda text,
    total numeric(14,2),
    digest_value text,
    validity_state text DEFAULT 'unchecked'::text NOT NULL,
    validity_checked_at timestamp with time zone,
    xml_ref text NOT NULL,
    pdf_ref text,
    cdr_ref text,
    labels jsonb DEFAULT '{}'::jsonb NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    amounts jsonb,
    affected_serie_numero text,
    affected_tipo text,
    CONSTRAINT reception_validity_state_check CHECK ((validity_state = ANY (ARRAY['unchecked'::text, 'valid'::text, 'not_found'::text, 'voided'::text, 'rejected'::text, 'unknown'::text])))
);

CREATE TABLE xhandler.report (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    sunat_env text NOT NULL,
    register text NOT NULL,
    format text NOT NULL,
    period text NOT NULL,
    status text DEFAULT 'pending'::text NOT NULL,
    file_ref text,
    file_name text,
    rows integer,
    detail text,
    job_id uuid,
    requested_by text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    done_at timestamp with time zone,
    CONSTRAINT report_format_check CHECK ((format = ANY (ARRAY['csv'::text, 'xlsx'::text, 'ple'::text, 'sire'::text]))),
    CONSTRAINT report_period_check CHECK ((period ~ '^[0-9]{4}(0[1-9]|1[0-2])$'::text)),
    CONSTRAINT report_register_check CHECK ((register = ANY (ARRAY['sales'::text, 'purchases'::text]))),
    CONSTRAINT report_status_check CHECK ((status = ANY (ARRAY['pending'::text, 'done'::text, 'failed'::text])))
);

CREATE TABLE xhandler.ruc_verification_failure (
    ruc text NOT NULL,
    at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.sender_domain (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    domain text NOT NULL,
    verification_token text NOT NULL,
    verified_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.series (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    sunat_env text NOT NULL,
    tipo_comprobante text NOT NULL,
    serie text NOT NULL,
    next_number bigint DEFAULT 1 NOT NULL,
    is_default boolean DEFAULT false NOT NULL,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT series_next_number_check CHECK ((next_number >= 1)),
    CONSTRAINT series_serie_check CHECK ((serie ~ '^[A-Z0-9]{4}$'::text)),
    CONSTRAINT series_sunat_env_check CHECK ((sunat_env = ANY (ARRAY['beta'::text, 'production'::text, 'fake'::text])))
);

CREATE TABLE xhandler.signature_log (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    document_id uuid NOT NULL,
    serie_numero text NOT NULL,
    signing_key_id uuid,
    digest_value text NOT NULL,
    actor text NOT NULL,
    at timestamp with time zone DEFAULT now() NOT NULL,
    platform_key_id uuid
);

CREATE TABLE xhandler.signing_key (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    key_ref text NOT NULL,
    certificate bytea NOT NULL,
    subject text NOT NULL,
    issuer text NOT NULL,
    serial text NOT NULL,
    ruc character(11),
    valid_from timestamp with time zone NOT NULL,
    valid_until timestamp with time zone NOT NULL,
    status text DEFAULT 'active'::text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    expiry_notified_days integer,
    CONSTRAINT signing_key_status_check CHECK ((status = ANY (ARRAY['active'::text, 'replaced'::text, 'revoked'::text])))
);

CREATE TABLE xhandler.sire_calendar (
    period text NOT NULL,
    ruc_last_digit smallint NOT NULL,
    due_date date NOT NULL,
    CONSTRAINT sire_calendar_period_check CHECK ((period ~ '^[0-9]{4}(0[1-9]|1[0-2])$'::text)),
    CONSTRAINT sire_calendar_ruc_last_digit_check CHECK (((ruc_last_digit >= 0) AND (ruc_last_digit <= 9)))
);

CREATE TABLE xhandler.sire_deadline_notice (
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    period text NOT NULL,
    notified_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.sire_period (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid NOT NULL,
    sunat_env text NOT NULL,
    book text NOT NULL,
    period text NOT NULL,
    status text NOT NULL,
    proposal_ticket text,
    proposal_ref text,
    reconciliation jsonb,
    replacement_ref text,
    replacement_ticket text,
    detail text,
    requested_by text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    submitting_since timestamp with time zone,
    poll_attempts integer DEFAULT 0 NOT NULL,
    next_poll_at timestamp with time zone DEFAULT now() NOT NULL,
    resume_status text,
    CONSTRAINT sire_period_book_check CHECK ((book = ANY (ARRAY['rvie'::text, 'rce'::text]))),
    CONSTRAINT sire_period_period_check CHECK ((period ~ '^[0-9]{4}(0[1-9]|1[0-2])$'::text)),
    CONSTRAINT sire_period_status_check CHECK ((status = ANY (ARRAY['requested'::text, 'proposal_ready'::text, 'submitting'::text, 'submitted'::text, 'accepted'::text, 'error'::text, 'credentials'::text, 'unknown'::text])))
);

CREATE TABLE xhandler.sunat_call (
    id bigint NOT NULL,
    endpoint text NOT NULL,
    at timestamp with time zone DEFAULT now() NOT NULL,
    healthy boolean NOT NULL,
    started_at timestamp with time zone
);

CREATE SEQUENCE xhandler.sunat_call_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE xhandler.sunat_call_id_seq OWNED BY xhandler.sunat_call.id;

CREATE TABLE xhandler.sunat_endpoint (
    id text NOT NULL,
    breaker_state text DEFAULT 'closed'::text NOT NULL,
    breaker_until timestamp with time zone,
    open_count integer DEFAULT 0 NOT NULL,
    concurrency_cap integer DEFAULT 50 NOT NULL,
    paused boolean DEFAULT false NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    half_open_at timestamp with time zone,
    CONSTRAINT sunat_endpoint_breaker_state_check CHECK ((breaker_state = ANY (ARRAY['closed'::text, 'open'::text, 'half_open'::text]))),
    CONSTRAINT sunat_endpoint_concurrency_cap_check CHECK ((concurrency_cap >= 1))
);

CREATE TABLE xhandler.domain (
    id uuid NOT NULL,
    name text NOT NULL,
    description text,
    status text DEFAULT 'active'::text NOT NULL,
    retention_years integer DEFAULT 10 NOT NULL,
    audit_hold boolean DEFAULT false NOT NULL,
    created_by text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    sending_paused boolean DEFAULT false NOT NULL,
    notification_email text,
    exit_requested_at timestamp with time zone,
    delete_after timestamp with time zone,
    archive_plan boolean DEFAULT false NOT NULL,
    CONSTRAINT domain_name_key UNIQUE (name),
    CONSTRAINT domain_name_check CHECK (((name ~ '^[-a-zA-Z0-9_]+$'::text) AND (length(name) <= 50))),
    CONSTRAINT domain_retention_minimum CHECK ((retention_years >= 5)),
    CONSTRAINT domain_status_check CHECK ((status = ANY (ARRAY['active'::text, 'suspended'::text, 'exited'::text])))
);

CREATE TABLE xhandler.domain_deletion (
    domain_id uuid NOT NULL,
    deleted_at timestamp with time zone NOT NULL,
    counts jsonb NOT NULL,
    files_deleted integer
);

CREATE TABLE xhandler.domain_export (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    status text DEFAULT 'pending'::text NOT NULL,
    parts jsonb DEFAULT '[]'::jsonb NOT NULL,
    documents integer,
    detail text,
    requested_by text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    done_at timestamp with time zone,
    job_id uuid,
    CONSTRAINT domain_export_status_check CHECK ((status = ANY (ARRAY['pending'::text, 'done'::text, 'failed'::text])))
);

-- Identity and access (pulpcore's RBAC, DESIGN.md §6): global tables, no row-level security.
-- Users mirror Keycloak (kind user: token sub; kind client: the service account's client id).
CREATE TABLE xhandler.app_user (
    id uuid NOT NULL,
    kind text NOT NULL,
    subject text NOT NULL,
    username text NOT NULL,
    email text,
    first_name text,
    last_name text,
    is_active boolean DEFAULT true NOT NULL,
    date_joined timestamp with time zone DEFAULT now() NOT NULL,
    last_login timestamp with time zone,
    CONSTRAINT app_user_kind_check CHECK ((kind = ANY (ARRAY['user'::text, 'client'::text])))
);

CREATE TABLE xhandler.app_group (
    id uuid NOT NULL,
    name text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.group_user (
    group_id uuid NOT NULL,
    user_id uuid NOT NULL
);

-- The catalog of xhandler.Permission, synced at startup (PermissionSync)
CREATE TABLE xhandler.permission (
    codename text NOT NULL,
    description text NOT NULL
);

CREATE TABLE xhandler.role (
    id uuid NOT NULL,
    name text NOT NULL,
    description text,
    locked boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.role_permission (
    role_id uuid NOT NULL,
    codename text NOT NULL
);

-- A role given to a user on one domain, or on every domain (domain_id NULL)
CREATE TABLE xhandler.user_role (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    role_id uuid NOT NULL,
    domain_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.group_role (
    id uuid NOT NULL,
    group_id uuid NOT NULL,
    role_id uuid NOT NULL,
    domain_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE xhandler.webhook_delivery (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    subscription_id uuid NOT NULL,
    event_id uuid NOT NULL,
    event_type text NOT NULL,
    payload jsonb NOT NULL,
    status text DEFAULT 'pending'::text NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone,
    last_status_code integer,
    last_error text,
    delivered_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT webhook_delivery_status_check CHECK ((status = ANY (ARRAY['pending'::text, 'delivered'::text, 'failed'::text])))
);

CREATE TABLE xhandler.webhook_subscription (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    url text NOT NULL,
    events text[] NOT NULL,
    ciphertext bytea NOT NULL,
    wrapped_data_key bytea NOT NULL,
    master_key_id text NOT NULL,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone
);

CREATE TABLE xhandler.worker (
    name text NOT NULL,
    role text NOT NULL,
    started_at timestamp with time zone DEFAULT now() NOT NULL,
    last_heartbeat timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE ONLY xhandler.document ATTACH PARTITION xhandler.document_default DEFAULT;

ALTER TABLE ONLY xhandler.document_event ATTACH PARTITION xhandler.document_event_default DEFAULT;

ALTER TABLE ONLY xhandler.job ALTER COLUMN seq SET DEFAULT nextval('xhandler.job_seq_seq'::regclass);

ALTER TABLE ONLY xhandler.sunat_call ALTER COLUMN id SET DEFAULT nextval('xhandler.sunat_call_id_seq'::regclass);

ALTER TABLE ONLY xhandler.access_token
    ADD CONSTRAINT access_token_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.access_token
    ADD CONSTRAINT access_token_token_hash_key UNIQUE (token_hash);

ALTER TABLE ONLY xhandler.adapter_token
    ADD CONSTRAINT adapter_token_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.adapter_token
    ADD CONSTRAINT adapter_token_token_hash_key UNIQUE (token_hash);

ALTER TABLE ONLY xhandler.catalog_entry
    ADD CONSTRAINT catalog_entry_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.company
    ADD CONSTRAINT company_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.conformity
    ADD CONSTRAINT conformity_document_id_key UNIQUE (document_id);

ALTER TABLE ONLY xhandler.conformity
    ADD CONSTRAINT conformity_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.credential
    ADD CONSTRAINT credential_company_id_kind_key UNIQUE (company_id, kind);

ALTER TABLE ONLY xhandler.credential
    ADD CONSTRAINT credential_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.daily_counter
    ADD CONSTRAINT daily_counter_pkey PRIMARY KEY (company_id, sunat_env, kind, day);

ALTER TABLE ONLY xhandler.delivery
    ADD CONSTRAINT delivery_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.document
    ADD CONSTRAINT document_pkey PRIMARY KEY (id, issue_year);

ALTER TABLE ONLY xhandler.document_default
    ADD CONSTRAINT document_default_pkey PRIMARY KEY (id, issue_year);

ALTER TABLE ONLY xhandler.document_draft
    ADD CONSTRAINT document_draft_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.document_event
    ADD CONSTRAINT document_event_pkey PRIMARY KEY (id, at);

ALTER TABLE ONLY xhandler.document_event_default
    ADD CONSTRAINT document_event_default_pkey PRIMARY KEY (id, at);

ALTER TABLE ONLY xhandler.document_file
    ADD CONSTRAINT document_file_document_id_kind_key UNIQUE (document_id, kind);

ALTER TABLE ONLY xhandler.document_file
    ADD CONSTRAINT document_file_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.email_suppression
    ADD CONSTRAINT email_suppression_pkey PRIMARY KEY (domain_id, address);

ALTER TABLE ONLY xhandler.endpoint_alert
    ADD CONSTRAINT endpoint_alert_pkey PRIMARY KEY (endpoint);

ALTER TABLE ONLY xhandler.exchange_rate
    ADD CONSTRAINT exchange_rate_pkey PRIMARY KEY (day);

ALTER TABLE ONLY xhandler.idempotency_key
    ADD CONSTRAINT idempotency_key_pkey PRIMARY KEY (domain_id, key);

ALTER TABLE ONLY xhandler.job
    ADD CONSTRAINT job_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.job_schedule
    ADD CONSTRAINT job_schedule_pkey PRIMARY KEY (name);

ALTER TABLE ONLY xhandler.job
    ADD CONSTRAINT job_seq_key UNIQUE (seq);

ALTER TABLE ONLY xhandler.notification
    ADD CONSTRAINT notification_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.notification_preference
    ADD CONSTRAINT notification_preference_pkey PRIMARY KEY (domain_id, kind);

ALTER TABLE ONLY xhandler.ops_snapshot
    ADD CONSTRAINT ops_snapshot_pkey PRIMARY KEY (name);

ALTER TABLE ONLY xhandler.platform_credential
    ADD CONSTRAINT platform_credential_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.platform_key
    ADD CONSTRAINT platform_key_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.pse_authorization
    ADD CONSTRAINT pse_authorization_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.pse_report
    ADD CONSTRAINT pse_report_pkey PRIMARY KEY (period);

ALTER TABLE ONLY xhandler.reception
    ADD CONSTRAINT reception_company_id_supplier_ruc_tipo_comprobante_serie_nu_key UNIQUE (company_id, supplier_ruc, tipo_comprobante, serie, numero);

ALTER TABLE ONLY xhandler.reception
    ADD CONSTRAINT reception_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.report
    ADD CONSTRAINT report_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.sender_domain
    ADD CONSTRAINT sender_domain_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.sender_domain
    ADD CONSTRAINT sender_domain_domain_id_domain_key UNIQUE (domain_id, domain);

ALTER TABLE ONLY xhandler.series
    ADD CONSTRAINT series_company_id_sunat_env_tipo_comprobante_serie_key UNIQUE (company_id, sunat_env, tipo_comprobante, serie);

ALTER TABLE ONLY xhandler.series
    ADD CONSTRAINT series_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.signature_log
    ADD CONSTRAINT signature_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.signing_key
    ADD CONSTRAINT signing_key_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.sire_calendar
    ADD CONSTRAINT sire_calendar_pkey PRIMARY KEY (period, ruc_last_digit);

ALTER TABLE ONLY xhandler.sire_deadline_notice
    ADD CONSTRAINT sire_deadline_notice_pkey PRIMARY KEY (company_id, period);

ALTER TABLE ONLY xhandler.sire_period
    ADD CONSTRAINT sire_period_company_id_sunat_env_book_period_key UNIQUE (company_id, sunat_env, book, period);

ALTER TABLE ONLY xhandler.sire_period
    ADD CONSTRAINT sire_period_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.sunat_call
    ADD CONSTRAINT sunat_call_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.sunat_endpoint
    ADD CONSTRAINT sunat_endpoint_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.domain_deletion
    ADD CONSTRAINT domain_deletion_pkey PRIMARY KEY (domain_id);

ALTER TABLE ONLY xhandler.domain_export
    ADD CONSTRAINT domain_export_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.app_user
    ADD CONSTRAINT app_user_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.app_user
    ADD CONSTRAINT app_user_username_key UNIQUE (username);

ALTER TABLE ONLY xhandler.app_user
    ADD CONSTRAINT app_user_kind_subject_key UNIQUE (kind, subject);

ALTER TABLE ONLY xhandler.app_group
    ADD CONSTRAINT app_group_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.app_group
    ADD CONSTRAINT app_group_name_key UNIQUE (name);

ALTER TABLE ONLY xhandler.group_user
    ADD CONSTRAINT group_user_pkey PRIMARY KEY (group_id, user_id);

ALTER TABLE ONLY xhandler.permission
    ADD CONSTRAINT permission_pkey PRIMARY KEY (codename);

ALTER TABLE ONLY xhandler.role
    ADD CONSTRAINT role_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.role
    ADD CONSTRAINT role_name_key UNIQUE (name);

ALTER TABLE ONLY xhandler.role_permission
    ADD CONSTRAINT role_permission_pkey PRIMARY KEY (role_id, codename);

ALTER TABLE ONLY xhandler.user_role
    ADD CONSTRAINT user_role_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.user_role
    ADD CONSTRAINT user_role_user_id_role_id_domain_id_key UNIQUE NULLS NOT DISTINCT (user_id, role_id, domain_id);

ALTER TABLE ONLY xhandler.group_role
    ADD CONSTRAINT group_role_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.group_role
    ADD CONSTRAINT group_role_group_id_role_id_domain_id_key UNIQUE NULLS NOT DISTINCT (group_id, role_id, domain_id);

ALTER TABLE ONLY xhandler.domain
    ADD CONSTRAINT domain_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.webhook_delivery
    ADD CONSTRAINT webhook_delivery_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.webhook_subscription
    ADD CONSTRAINT webhook_subscription_pkey PRIMARY KEY (id);

ALTER TABLE ONLY xhandler.worker
    ADD CONSTRAINT worker_pkey PRIMARY KEY (name);

CREATE INDEX access_token_document ON xhandler.access_token USING btree (document_id);

CREATE UNIQUE INDEX catalog_entry_key ON xhandler.catalog_entry USING btree (company_id, kind, key) WHERE (deleted_at IS NULL);

CREATE INDEX catalog_entry_search ON xhandler.catalog_entry USING gin (data jsonb_path_ops);

CREATE UNIQUE INDEX company_ruc_env_verified ON xhandler.company USING btree (ruc, sunat_env) WHERE (active AND (ruc_verified_at IS NOT NULL));

CREATE INDEX company_domain ON xhandler.company USING btree (domain_id);

CREATE INDEX conformity_open ON xhandler.conformity USING btree (checked_at NULLS FIRST) WHERE (state = 'pending'::text);

CREATE INDEX credential_master_key ON xhandler.credential USING btree (master_key_id);

CREATE INDEX delivery_document ON xhandler.delivery USING btree (document_id, at);

CREATE INDEX document_attempt_job ON ONLY xhandler.document USING btree (attempt_job_id) WHERE (attempt_job_id IS NOT NULL);

CREATE INDEX document_company_status ON ONLY xhandler.document USING btree (company_id, status);

CREATE INDEX document_customer_nombre ON ONLY xhandler.document USING btree (domain_id, lower(customer_nombre) text_pattern_ops);

CREATE INDEX document_customer_numero ON ONLY xhandler.document USING btree (domain_id, customer_numero, created_at);

CREATE INDEX document_default_attempt_job_id_idx ON xhandler.document_default USING btree (attempt_job_id) WHERE (attempt_job_id IS NOT NULL);

CREATE INDEX document_default_company_id_status_idx ON xhandler.document_default USING btree (company_id, status);

CREATE UNIQUE INDEX document_number ON ONLY xhandler.document USING btree (company_id, sunat_env, tipo_comprobante, serie, numero, issue_year) WHERE (origin <> 'ose_inbound'::text);

CREATE UNIQUE INDEX document_default_company_id_sunat_env_tipo_comprobante_seri_idx ON xhandler.document_default USING btree (company_id, sunat_env, tipo_comprobante, serie, numero, issue_year) WHERE (origin <> 'ose_inbound'::text);

CREATE INDEX document_pse ON ONLY xhandler.document USING btree (created_at) WHERE (emission_mode = 'pse'::text);

CREATE INDEX document_default_created_at_idx ON xhandler.document_default USING btree (created_at) WHERE (emission_mode = 'pse'::text);

CREATE INDEX document_due ON ONLY xhandler.document USING btree (endpoint, deadline_at) WHERE ((status = ANY (ARRAY['pending_send'::text, 'in_progress'::text, 'unknown'::text])) AND (next_attempt_at IS NOT NULL));

CREATE INDEX document_default_endpoint_deadline_at_idx ON xhandler.document_default USING btree (endpoint, deadline_at) WHERE ((status = ANY (ARRAY['pending_send'::text, 'in_progress'::text, 'unknown'::text])) AND (next_attempt_at IS NOT NULL));

CREATE INDEX document_labels ON ONLY xhandler.document USING gin (labels);

CREATE INDEX document_default_labels_idx ON xhandler.document_default USING gin (labels);

CREATE INDEX document_open ON ONLY xhandler.document USING btree (status) WHERE (status = ANY (ARRAY['pending_send'::text, 'in_progress'::text, 'unknown'::text, 'exception'::text, 'voiding'::text]));

CREATE INDEX document_default_status_idx ON xhandler.document_default USING btree (status) WHERE (status = ANY (ARRAY['pending_send'::text, 'in_progress'::text, 'unknown'::text, 'exception'::text, 'voiding'::text]));

CREATE INDEX document_domain_created ON ONLY xhandler.document USING btree (domain_id, created_at);

CREATE INDEX document_default_domain_id_created_at_idx ON xhandler.document_default USING btree (domain_id, created_at);

CREATE INDEX document_default_domain_id_customer_numero_created_at_idx ON xhandler.document_default USING btree (domain_id, customer_numero, created_at);

CREATE INDEX document_default_domain_id_lower_idx ON xhandler.document_default USING btree (domain_id, lower(customer_nombre) text_pattern_ops);

CREATE INDEX document_voided_by ON ONLY xhandler.document USING btree (voided_by_document_id) WHERE (voided_by_document_id IS NOT NULL);

CREATE INDEX document_default_voided_by_document_id_idx ON xhandler.document_default USING btree (voided_by_document_id) WHERE (voided_by_document_id IS NOT NULL);

CREATE INDEX document_draft_deleted ON xhandler.document_draft USING btree (deleted_at) WHERE (deleted_at IS NOT NULL);

CREATE INDEX document_draft_list ON xhandler.document_draft USING btree (domain_id, status, created_at DESC) WHERE (deleted_at IS NULL);

CREATE INDEX document_event_document ON ONLY xhandler.document_event USING btree (document_id, at);

CREATE INDEX document_event_default_document_id_at_idx ON xhandler.document_event_default USING btree (document_id, at);

CREATE INDEX idempotency_key_created ON xhandler.idempotency_key USING btree (created_at);

CREATE INDEX job_finished ON xhandler.job USING btree (finished_at) WHERE (state = ANY (ARRAY['completed'::text, 'failed'::text, 'canceled'::text]));

CREATE INDEX job_resources ON xhandler.job USING gin (reserved_resources) WHERE (state = ANY (ARRAY['waiting'::text, 'running'::text, 'canceling'::text]));

CREATE INDEX job_domain ON xhandler.job USING btree (domain_id, created_at);

CREATE INDEX job_unblocked ON xhandler.job USING btree (unblocked_at) WHERE ((state = 'waiting'::text) AND (unblocked_at IS NOT NULL));

CREATE INDEX job_waiting ON xhandler.job USING btree (priority_class, seq) WHERE (state = 'waiting'::text);

CREATE INDEX job_worker ON xhandler.job USING btree (worker) WHERE (state = ANY (ARRAY['running'::text, 'canceling'::text]));

CREATE INDEX notification_domain ON xhandler.notification USING btree (domain_id, created_at DESC);

CREATE INDEX platform_credential_purpose ON xhandler.platform_credential USING btree (purpose) WHERE active;

CREATE UNIQUE INDEX platform_key_active ON xhandler.platform_key USING btree (purpose) WHERE (status = 'active'::text);

CREATE UNIQUE INDEX pse_authorization_active ON xhandler.pse_authorization USING btree (company_id) WHERE (revoked_at IS NULL);

CREATE INDEX reception_period ON xhandler.reception USING btree (company_id, fecha_emision);

CREATE INDEX report_company ON xhandler.report USING btree (company_id, created_at DESC);

CREATE INDEX ruc_verification_failure_ruc_at ON xhandler.ruc_verification_failure USING btree (ruc, at);

CREATE INDEX signature_log_domain_at ON xhandler.signature_log USING btree (domain_id, at);

CREATE UNIQUE INDEX signing_key_active ON xhandler.signing_key USING btree (company_id) WHERE (status = 'active'::text);

CREATE INDEX sunat_call_endpoint_at ON xhandler.sunat_call USING btree (endpoint, at);

CREATE INDEX group_user_user ON xhandler.group_user USING btree (user_id);

CREATE INDEX user_role_domain ON xhandler.user_role USING btree (domain_id);

CREATE INDEX group_role_domain ON xhandler.group_role USING btree (domain_id);

CREATE INDEX webhook_delivery_due ON xhandler.webhook_delivery USING btree (next_attempt_at) WHERE (status = 'pending'::text);

CREATE INDEX webhook_delivery_subscription ON xhandler.webhook_delivery USING btree (subscription_id, created_at);

CREATE INDEX webhook_subscription_domain ON xhandler.webhook_subscription USING btree (domain_id) WHERE (deleted_at IS NULL);

ALTER INDEX xhandler.document_attempt_job ATTACH PARTITION xhandler.document_default_attempt_job_id_idx;

ALTER INDEX xhandler.document_company_status ATTACH PARTITION xhandler.document_default_company_id_status_idx;

ALTER INDEX xhandler.document_number ATTACH PARTITION xhandler.document_default_company_id_sunat_env_tipo_comprobante_seri_idx;

ALTER INDEX xhandler.document_pse ATTACH PARTITION xhandler.document_default_created_at_idx;

ALTER INDEX xhandler.document_due ATTACH PARTITION xhandler.document_default_endpoint_deadline_at_idx;

ALTER INDEX xhandler.document_labels ATTACH PARTITION xhandler.document_default_labels_idx;

ALTER INDEX xhandler.document_pkey ATTACH PARTITION xhandler.document_default_pkey;

ALTER INDEX xhandler.document_open ATTACH PARTITION xhandler.document_default_status_idx;

ALTER INDEX xhandler.document_domain_created ATTACH PARTITION xhandler.document_default_domain_id_created_at_idx;

ALTER INDEX xhandler.document_customer_numero ATTACH PARTITION xhandler.document_default_domain_id_customer_numero_created_at_idx;

ALTER INDEX xhandler.document_customer_nombre ATTACH PARTITION xhandler.document_default_domain_id_lower_idx;

ALTER INDEX xhandler.document_voided_by ATTACH PARTITION xhandler.document_default_voided_by_document_id_idx;

ALTER INDEX xhandler.document_event_document ATTACH PARTITION xhandler.document_event_default_document_id_at_idx;

ALTER INDEX xhandler.document_event_pkey ATTACH PARTITION xhandler.document_event_default_pkey;

ALTER TABLE ONLY xhandler.access_token
    ADD CONSTRAINT access_token_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.adapter_token
    ADD CONSTRAINT adapter_token_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.adapter_token
    ADD CONSTRAINT adapter_token_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.catalog_entry
    ADD CONSTRAINT catalog_entry_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.catalog_entry
    ADD CONSTRAINT catalog_entry_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.company
    ADD CONSTRAINT company_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.conformity
    ADD CONSTRAINT conformity_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.conformity
    ADD CONSTRAINT conformity_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.credential
    ADD CONSTRAINT credential_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.credential
    ADD CONSTRAINT credential_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.daily_counter
    ADD CONSTRAINT daily_counter_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.daily_counter
    ADD CONSTRAINT daily_counter_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.delivery
    ADD CONSTRAINT delivery_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.document_draft
    ADD CONSTRAINT document_draft_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.document_draft
    ADD CONSTRAINT document_draft_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.document_file
    ADD CONSTRAINT document_file_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.email_suppression
    ADD CONSTRAINT email_suppression_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.idempotency_key
    ADD CONSTRAINT idempotency_key_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.job
    ADD CONSTRAINT job_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.notification_preference
    ADD CONSTRAINT notification_preference_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.notification
    ADD CONSTRAINT notification_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.pse_authorization
    ADD CONSTRAINT pse_authorization_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.pse_authorization
    ADD CONSTRAINT pse_authorization_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.reception
    ADD CONSTRAINT reception_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.reception
    ADD CONSTRAINT reception_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.report
    ADD CONSTRAINT report_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.report
    ADD CONSTRAINT report_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.sender_domain
    ADD CONSTRAINT sender_domain_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.series
    ADD CONSTRAINT series_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.series
    ADD CONSTRAINT series_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.signature_log
    ADD CONSTRAINT signature_log_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.signing_key
    ADD CONSTRAINT signing_key_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.signing_key
    ADD CONSTRAINT signing_key_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.sire_deadline_notice
    ADD CONSTRAINT sire_deadline_notice_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.sire_deadline_notice
    ADD CONSTRAINT sire_deadline_notice_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.sire_period
    ADD CONSTRAINT sire_period_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id);

ALTER TABLE ONLY xhandler.sire_period
    ADD CONSTRAINT sire_period_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.domain_export
    ADD CONSTRAINT domain_export_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.group_user
    ADD CONSTRAINT group_user_group_id_fkey FOREIGN KEY (group_id) REFERENCES xhandler.app_group(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.group_user
    ADD CONSTRAINT group_user_user_id_fkey FOREIGN KEY (user_id) REFERENCES xhandler.app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.role_permission
    ADD CONSTRAINT role_permission_role_id_fkey FOREIGN KEY (role_id) REFERENCES xhandler.role(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.role_permission
    ADD CONSTRAINT role_permission_codename_fkey FOREIGN KEY (codename) REFERENCES xhandler.permission(codename) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.user_role
    ADD CONSTRAINT user_role_user_id_fkey FOREIGN KEY (user_id) REFERENCES xhandler.app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.user_role
    ADD CONSTRAINT user_role_role_id_fkey FOREIGN KEY (role_id) REFERENCES xhandler.role(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.user_role
    ADD CONSTRAINT user_role_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.group_role
    ADD CONSTRAINT group_role_group_id_fkey FOREIGN KEY (group_id) REFERENCES xhandler.app_group(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.group_role
    ADD CONSTRAINT group_role_role_id_fkey FOREIGN KEY (role_id) REFERENCES xhandler.role(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.group_role
    ADD CONSTRAINT group_role_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id) ON DELETE CASCADE;

ALTER TABLE ONLY xhandler.webhook_delivery
    ADD CONSTRAINT webhook_delivery_subscription_id_fkey FOREIGN KEY (subscription_id) REFERENCES xhandler.webhook_subscription(id);

ALTER TABLE ONLY xhandler.webhook_delivery
    ADD CONSTRAINT webhook_delivery_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE ONLY xhandler.webhook_subscription
    ADD CONSTRAINT webhook_subscription_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id);

ALTER TABLE xhandler.access_token ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.adapter_token ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.catalog_entry ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.company ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.conformity ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.credential ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.daily_counter ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.delivery ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.document ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.document_default ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.document_draft ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.document_event ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.document_event_default ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.document_file ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.email_suppression ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.idempotency_key ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.job ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.notification ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.notification_preference ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.pse_authorization ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.reception ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.report ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.sender_domain ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.series ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.signature_log ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.signing_key ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.sire_deadline_notice ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.sire_period ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.domain ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.domain_export ENABLE ROW LEVEL SECURITY;

CREATE POLICY domain_isolation ON xhandler.access_token USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.adapter_token USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.catalog_entry USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.company USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.conformity USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.credential USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.daily_counter USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.delivery USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.document USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.document_draft USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.document_event USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.document_file USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.email_suppression USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.idempotency_key USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.job USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.notification USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.notification_preference USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.pse_authorization USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.reception USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.report USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.sender_domain USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.series USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.signature_log USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.signing_key USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.sire_deadline_notice USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.sire_period USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.domain USING ((id = xhandler.current_domain())) WITH CHECK ((id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.domain_export USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.webhook_delivery USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

CREATE POLICY domain_isolation ON xhandler.webhook_subscription USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));

ALTER TABLE xhandler.webhook_delivery ENABLE ROW LEVEL SECURITY;

ALTER TABLE xhandler.webhook_subscription ENABLE ROW LEVEL SECURITY;

GRANT USAGE ON SCHEMA xhandler TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.access_token_document(p_hash text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.access_token_document(p_hash text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.adapter_token_company(p_hash text, p_kind text) FROM PUBLIC;

REVOKE ALL ON FUNCTION xhandler.adapter_token_company_v2(p_hash text, p_kind text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.adapter_token_company_v2(p_hash text, p_kind text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.admin_domains(p_q text, p_limit integer, p_offset integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.all_domain_ids() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.all_domain_ids() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.approve_pse_authorization(p_id uuid, p_by text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.approve_pse_authorization(p_id uuid, p_by text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.backlog_stats() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.backlog_stats() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.boletas_needing_summary(p_today date) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.boletas_needing_summary(p_today date) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.cancel_job_any(p_job uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.cancel_job_any(p_job uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.cancel_domain_job(p_job uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.cancel_domain_job(p_job uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.claimable_jobs(p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.claimable_jobs(p_limit integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.conformities_to_check(p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.conformities_to_check(p_limit integer) TO xhandler_app;

GRANT ALL ON FUNCTION xhandler.current_domain() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.delete_dead_workers(p_ttl interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.delete_dead_workers(p_ttl interval) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.dispatch_schedules() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.dispatch_schedules() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.document_health() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.document_health() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.document_domain(p_document uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.document_domain(p_document uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.documents_at_risk(p_horizon interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.documents_at_risk(p_horizon interval) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.documents_without_amounts(p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.documents_without_amounts(p_limit integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.enqueue_platform_job(p_id uuid, p_name text, p_priority smallint, p_args jsonb, p_resources text[], p_credential_key text, p_credential_slots integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.enqueue_platform_job(p_id uuid, p_name text, p_priority smallint, p_args jsonb, p_resources text[], p_credential_key text, p_credential_slots integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.ensure_partitions(p_day date) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.ensure_partitions(p_day date) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.expired_documents(p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.expired_documents(p_limit integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.expiring_certificates(p_days integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.expiring_certificates(p_days integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.finish_job(p_id uuid, p_worker text, p_state text, p_result jsonb, p_error jsonb) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.finish_job(p_id uuid, p_worker text, p_state text, p_result jsonb, p_error jsonb) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.job_backlog() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.job_backlog() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.job_cancel_requested(p_id uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.job_cancel_requested(p_id uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.job_summary(p_id uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.job_summary(p_id uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.job_domain(p_job uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.job_domain(p_job uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.jobs_of_dead_workers(p_ttl interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.jobs_of_dead_workers(p_ttl interval) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.lease_webhook_deliveries(p_limit integer, p_lease interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.lease_webhook_deliveries(p_limit integer, p_lease interval) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.domain_permissions(p_domain uuid, p_user uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domain_permissions(p_domain uuid, p_user uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.migration_history() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.migration_history() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.pending_pse_authorizations() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.pending_pse_authorizations() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.pse_authorization_evidence(p_id uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.pse_authorization_evidence(p_id uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.pse_outcomes(p_from timestamp with time zone, p_to timestamp with time zone) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.pse_outcomes(p_from timestamp with time zone, p_to timestamp with time zone) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.public_document_status(p_ruc text, p_tipo text, p_serie text, p_numero bigint, p_fecha date, p_total numeric) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.public_document_status(p_ruc text, p_tipo text, p_serie text, p_numero bigint, p_fecha date, p_total numeric) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.purge_deleted_drafts(p_days integer, p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_deleted_drafts(p_days integer, p_limit integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.purge_documents(p_domain uuid, p_ids uuid[]) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_documents(p_domain uuid, p_ids uuid[]) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.purge_idempotency_keys(p_age interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_idempotency_keys(p_age interval) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.purge_jobs(p_age interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_jobs(p_age interval) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.purge_domain(p_domain uuid, p_files integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_domain(p_domain uuid, p_files integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.queue_stats() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.queue_stats() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.recent_failed_verifications(p_ruc text, p_window interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.recent_failed_verifications(p_ruc text, p_window interval) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.receptions_to_check(p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.receptions_to_check(p_limit integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.receptions_without_amounts(p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.receptions_without_amounts(p_limit integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.reconcile(p_lease interval, p_slots jsonb) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.reconcile(p_lease interval, p_slots jsonb) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.record_failed_verification(p_ruc text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.record_failed_verification(p_ruc text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.recover_job(p_id uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.recover_job(p_id uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.requeue_stuck_documents() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.requeue_stuck_documents() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.rewrap_platform_key(p_id uuid, p_key_ref text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.rewrap_platform_key(p_id uuid, p_key_ref text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.running_jobs() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.running_jobs() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.sire_deadlines_due(p_days integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.sire_deadlines_due(p_days integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.sire_periods_to_poll(p_limit integer) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.sire_periods_to_poll(p_limit integer) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.start_job(p_id uuid, p_worker text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.start_job(p_id uuid, p_worker text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.domain_file_refs(p_domain uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domain_file_refs(p_domain uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.domain_id_by_name(p_name text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domain_id_by_name(p_name text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.domain_name(p_domain uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domain_name(p_domain uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.domains_of(p_user uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domains_of(p_user uuid) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.domains_to_delete() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domains_to_delete() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.domains_waiting_on(p_endpoint text) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domains_waiting_on(p_endpoint text) TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.unblock_jobs() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.unblock_jobs() TO xhandler_app;

REVOKE ALL ON FUNCTION xhandler.update_breakers(p_min_calls integer, p_base_open interval, p_max_open interval) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.update_breakers(p_min_calls integer, p_base_open interval, p_max_open interval) TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.access_token TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.adapter_token TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.catalog_entry TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.company TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.conformity TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.credential TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.daily_counter TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.delivery TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.document TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.document_draft TO xhandler_app;

GRANT SELECT,INSERT ON TABLE xhandler.document_event TO xhandler_app;

GRANT SELECT,INSERT ON TABLE xhandler.document_file TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.email_suppression TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.endpoint_alert TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.exchange_rate TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.idempotency_key TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.job TO xhandler_app;

GRANT SELECT ON TABLE xhandler.job_schedule TO xhandler_app;

GRANT USAGE ON SEQUENCE xhandler.job_seq_seq TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.notification TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.notification_preference TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.ops_snapshot TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.platform_credential TO xhandler_app;

GRANT SELECT,INSERT ON TABLE xhandler.platform_key TO xhandler_app;

GRANT UPDATE(status) ON TABLE xhandler.platform_key TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.pse_authorization TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.pse_report TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.reception TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.report TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.sender_domain TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.series TO xhandler_app;

GRANT SELECT,INSERT ON TABLE xhandler.signature_log TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.signing_key TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.sire_calendar TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.sire_deadline_notice TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.sire_period TO xhandler_app;

GRANT SELECT,INSERT ON TABLE xhandler.sunat_call TO xhandler_app;

GRANT USAGE ON SEQUENCE xhandler.sunat_call_id_seq TO xhandler_app;

GRANT SELECT,UPDATE ON TABLE xhandler.sunat_endpoint TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.domain TO xhandler_app;

GRANT SELECT ON TABLE xhandler.domain_deletion TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.domain_export TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.app_user TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.app_group TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.group_user TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.permission TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.role TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.role_permission TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.user_role TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.group_role TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.webhook_delivery TO xhandler_app;

GRANT SELECT,INSERT,DELETE,UPDATE ON TABLE xhandler.webhook_subscription TO xhandler_app;

GRANT SELECT,INSERT,UPDATE ON TABLE xhandler.worker TO xhandler_app;

ALTER DEFAULT PRIVILEGES IN SCHEMA xhandler GRANT SELECT,INSERT,DELETE,UPDATE ON TABLES TO xhandler_app;

-- Recurring platform jobs (DESIGN.md §10)
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('partitions', 'platform.partitions', 86400, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('job-purge', 'platform.job-purge', 3600, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('webhooks', 'webhooks.deliver', 2, 3, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('boleta-summary-fallback', 'documents.boleta-summary-fallback', 3600, 2, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('deadline-alerts', 'documents.deadline-alerts', 600, 2, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('idempotency-purge', 'platform.idempotency-purge', 3600, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('exchange-rates', 'platform.exchange-rates', 21600, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('certificate-expiry', 'platform.certificate-expiry', 86400, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('sunat-health', 'platform.sunat-health', 60, 3, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('pse-report', 'platform.pse-report', 21600, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('reception-validity', 'receptions.validity', 900, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('sire-poll', 'sire.poll', 300, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('conformity-poll', 'conformity.poll', 3600, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('sire-deadlines', 'sire.deadlines', 86400, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('amounts-backfill', 'documents.amounts-backfill', 600, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('retention-purge', 'retention.purge', 86400, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('domain-exit-deletion', 'domains.exit-deletion', 86400, 4, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('ops-snapshot', 'ops.snapshot', 30, 2, now(), NULL, true);
INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled) VALUES ('drafts-purge', 'drafts.purge', 86400, 4, now(), NULL, true);

-- Partitions of the current period; the platform.partitions job keeps them ahead
SELECT xhandler.ensure_partitions(current_date);

RESET check_function_bodies;
