-- Companies are deleted for good with their data, as pulpcore deletes a repository (DESIGN.md §6):
-- DELETE …/companies/{id} marks the company deleted (deleted_at) and a job removes its rows and
-- the files only it used. An hourly schedule re-enqueues deletions whose job failed.

-- Storage keys the company's rows reference (read before its rows go)
CREATE FUNCTION xhandler.company_file_refs(p_domain uuid, p_company uuid) RETURNS SETOF text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT f.storage_key FROM document_file f
    WHERE f.domain_id = p_domain AND f.document_id IN (SELECT id FROM document WHERE domain_id = p_domain AND company_id = p_company)
    UNION SELECT xml_ref FROM reception WHERE domain_id = p_domain AND company_id = p_company
    UNION SELECT pdf_ref FROM reception WHERE domain_id = p_domain AND company_id = p_company AND pdf_ref IS NOT NULL
    UNION SELECT cdr_ref FROM reception WHERE domain_id = p_domain AND company_id = p_company AND cdr_ref IS NOT NULL
    UNION SELECT file_ref FROM report WHERE domain_id = p_domain AND company_id = p_company AND file_ref IS NOT NULL
    UNION SELECT proposal_ref FROM sire_period WHERE domain_id = p_domain AND company_id = p_company AND proposal_ref IS NOT NULL
    UNION SELECT replacement_ref FROM sire_period WHERE domain_id = p_domain AND company_id = p_company AND replacement_ref IS NOT NULL
    UNION SELECT evidence_ref FROM pse_authorization WHERE domain_id = p_domain AND company_id = p_company AND evidence_ref IS NOT NULL
    UNION SELECT logo_ref FROM company WHERE domain_id = p_domain AND id = p_company AND logo_ref IS NOT NULL
$$;

-- The company's private keys in the vault (deleted after its rows go)
CREATE FUNCTION xhandler.company_key_refs(p_domain uuid, p_company uuid) RETURNS SETOF text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT key_ref FROM signing_key WHERE domain_id = p_domain AND company_id = p_company $$;

-- Deletes a deleted company's rows for good: its documents' child rows, then every row of every
-- table with a company_id (in as many passes as foreign keys need), then the company. A company
-- already gone (its domain was deleted meanwhile) is a no-op. Returns the rows deleted per table.
CREATE FUNCTION xhandler.purge_company(p_domain uuid, p_company uuid) RETURNS jsonb
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $_$
DECLARE
    t record;
    n bigint;
    counts jsonb := '{}';
    pass int := 0;
    failed boolean;
    v_docs uuid[];
BEGIN
    IF NOT EXISTS (SELECT 1 FROM company WHERE id = p_company AND domain_id = p_domain) THEN
        RETURN counts;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM company WHERE id = p_company AND domain_id = p_domain AND deleted_at IS NOT NULL) THEN
        RAISE EXCEPTION 'company % is not being deleted', p_company;
    END IF;
    v_docs := ARRAY(SELECT id FROM document WHERE domain_id = p_domain AND company_id = p_company);
    -- Rows hanging from its documents (events, files, deliveries, links, notifications, signature log…)
    FOR t IN
        SELECT c.relname FROM pg_class c JOIN pg_namespace s ON s.oid = c.relnamespace
        JOIN pg_attribute a ON a.attrelid = c.oid AND a.attname = 'document_id' AND NOT a.attisdropped
        WHERE s.nspname = 'xhandler' AND c.relkind IN ('r', 'p') AND NOT c.relispartition
        ORDER BY c.relname
    LOOP
        EXECUTE format('DELETE FROM xhandler.%I WHERE domain_id = $1 AND document_id = ANY ($2)', t.relname) USING p_domain, v_docs;
        GET DIAGNOSTICS n = ROW_COUNT;
        IF n > 0 THEN
            counts := jsonb_set(counts, ARRAY[t.relname], to_jsonb(n));
        END IF;
    END LOOP;
    DELETE FROM signature_log WHERE domain_id = p_domain
        AND signing_key_id IN (SELECT id FROM signing_key WHERE domain_id = p_domain AND company_id = p_company);
    LOOP
        pass := pass + 1;
        failed := false;
        FOR t IN
            SELECT c.relname FROM pg_class c JOIN pg_namespace s ON s.oid = c.relnamespace
            JOIN pg_attribute a ON a.attrelid = c.oid AND a.attname = 'company_id' AND NOT a.attisdropped
            WHERE s.nspname = 'xhandler' AND c.relkind IN ('r', 'p') AND NOT c.relispartition
            ORDER BY c.relname
        LOOP
            BEGIN
                EXECUTE format('DELETE FROM xhandler.%I WHERE domain_id = $1 AND company_id = $2', t.relname) USING p_domain, p_company;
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
        RAISE EXCEPTION 'company % still has dependent rows after % passes', p_company, pass;
    END IF;
    DELETE FROM company WHERE id = p_company AND domain_id = p_domain;
    RETURN counts;
END
$_$;

-- Deletions whose job is gone (failed or never ran): domains still deleting, companies still
-- marked deleted (outside a deleting domain, whose deletion takes them)
CREATE FUNCTION xhandler.pending_deletions() RETURNS TABLE(domain_id uuid, company_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.id, NULL::uuid FROM domain d
    WHERE d.status = 'deleting' AND NOT EXISTS (
        SELECT 1 FROM job j WHERE j.name = 'domains.delete' AND j.state IN ('waiting', 'running', 'canceling')
          AND j.args ->> 'domain_id' = CAST(d.id AS text))
    UNION ALL
    SELECT c.domain_id, c.id FROM company c JOIN domain d ON d.id = c.domain_id AND d.status <> 'deleting'
    WHERE c.deleted_at IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM job j WHERE j.name = 'companies.delete' AND j.state IN ('waiting', 'running', 'canceling')
          AND j.args ->> 'company_id' = CAST(c.id AS text))
$$;

REVOKE ALL ON FUNCTION xhandler.company_file_refs(p_domain uuid, p_company uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.company_file_refs(p_domain uuid, p_company uuid) TO xhandler_app;
REVOKE ALL ON FUNCTION xhandler.company_key_refs(p_domain uuid, p_company uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.company_key_refs(p_domain uuid, p_company uuid) TO xhandler_app;
REVOKE ALL ON FUNCTION xhandler.purge_company(p_domain uuid, p_company uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.purge_company(p_domain uuid, p_company uuid) TO xhandler_app;
REVOKE ALL ON FUNCTION xhandler.pending_deletions() FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.pending_deletions() TO xhandler_app;

INSERT INTO xhandler.job_schedule (name, job_name, interval_seconds, priority_class, next_run_at, last_job_id, enabled)
VALUES ('deletions-recover', 'deletions.recover', 3600, 4, now(), NULL, true);
