-- Phase 5 of the pulpcore alignment: the domain carries only pulpcore's fields. Sending holds and
-- the notification address become resources of their own; exports hang from exporters (pulpcore's
-- Exporter/Export); the platform console's domain list goes (the superuser sees every domain).

-- Sending holds: a hold on the whole domain (company_id NULL) or on one company
CREATE TABLE xhandler.sending_hold (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    company_id uuid,
    created_by text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT sending_hold_pkey PRIMARY KEY (id),
    CONSTRAINT sending_hold_scope_key UNIQUE NULLS NOT DISTINCT (domain_id, company_id),
    CONSTRAINT sending_hold_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id),
    CONSTRAINT sending_hold_company_id_fkey FOREIGN KEY (company_id) REFERENCES xhandler.company(id)
);
ALTER TABLE xhandler.sending_hold ENABLE ROW LEVEL SECURITY;
CREATE POLICY domain_isolation ON xhandler.sending_hold USING ((domain_id = xhandler.current_domain()))
    WITH CHECK ((domain_id = xhandler.current_domain()));
GRANT SELECT, INSERT, DELETE ON TABLE xhandler.sending_hold TO xhandler_app;

INSERT INTO xhandler.sending_hold (id, domain_id, company_id, created_by)
SELECT gen_random_uuid(), id, NULL, 'migration' FROM xhandler.domain WHERE sending_paused;
INSERT INTO xhandler.sending_hold (id, domain_id, company_id, created_by)
SELECT gen_random_uuid(), domain_id, id, 'migration' FROM xhandler.company WHERE sending_paused;

CREATE TRIGGER sending_hold_drop_object_roles AFTER DELETE ON xhandler.sending_hold
    FOR EACH ROW EXECUTE FUNCTION xhandler.drop_object_roles('sendinghold');

-- The reconciler skips held documents through the holds
CREATE OR REPLACE FUNCTION xhandler.reconcile(p_lease interval, p_slots jsonb) RETURNS integer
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
            WHERE doc.endpoint = e.id
              AND doc.status IN ('pending_send', 'in_progress', 'unknown')
              AND doc.next_attempt_at <= now()
              AND doc.hold_reason IS DISTINCT FROM 'operator'
              AND doc.summary_document_id IS NULL
              AND NOT EXISTS (SELECT FROM sending_hold h WHERE h.domain_id = doc.domain_id
                              AND (h.company_id IS NULL OR h.company_id = doc.company_id))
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

CREATE OR REPLACE FUNCTION xhandler.document_health() RETURNS TABLE(exception bigint, unknown_stale bigint, past_deadline bigint, pending bigint)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT count(*) FILTER (WHERE d.status = 'exception' AND d.updated_at > now() - interval '1 day'),
           count(*) FILTER (WHERE d.status = 'unknown' AND d.updated_at < now() - interval '1 hour'),
           count(*) FILTER (WHERE d.status IN ('pending_send', 'in_progress', 'unknown') AND d.deadline_at < now()),
           count(*) FILTER (WHERE d.status IN ('pending_send', 'in_progress', 'unknown'))
    FROM document d
    WHERE d.status IN ('exception', 'unknown', 'pending_send', 'in_progress')
      AND d.sunat_env = 'production' AND d.hold_reason IS NULL
      AND NOT EXISTS (SELECT FROM sending_hold h WHERE h.domain_id = d.domain_id AND h.company_id IS NULL)
$$;

-- The platform console's domain list is gone: the superuser lists domains through the domain API
DROP FUNCTION xhandler.admin_domains(text, integer, integer);
DROP FUNCTION IF EXISTS xhandler.admin_domain(uuid);
DROP FUNCTION IF EXISTS xhandler.count_admin_domains(text);

ALTER TABLE xhandler.domain DROP COLUMN sending_paused;
ALTER TABLE xhandler.company DROP COLUMN sending_paused;

-- The notification address lives in the notification settings, not on the domain
CREATE TABLE xhandler.notification_setting (
    domain_id uuid NOT NULL,
    notification_email text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT notification_setting_pkey PRIMARY KEY (domain_id),
    CONSTRAINT notification_setting_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id)
);
ALTER TABLE xhandler.notification_setting ENABLE ROW LEVEL SECURITY;
CREATE POLICY domain_isolation ON xhandler.notification_setting USING ((domain_id = xhandler.current_domain()))
    WITH CHECK ((domain_id = xhandler.current_domain()));
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE xhandler.notification_setting TO xhandler_app;
INSERT INTO xhandler.notification_setting (domain_id, notification_email)
SELECT id, notification_email FROM xhandler.domain WHERE notification_email IS NOT NULL;
ALTER TABLE xhandler.domain DROP COLUMN notification_email;

-- Exporters (pulpcore's Exporter): a named exporter of the domain; each export belongs to one
CREATE TABLE xhandler.exporter (
    id uuid NOT NULL,
    domain_id uuid NOT NULL,
    name text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT exporter_pkey PRIMARY KEY (id),
    CONSTRAINT exporter_domain_id_name_key UNIQUE (domain_id, name),
    CONSTRAINT exporter_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES xhandler.domain(id)
);
ALTER TABLE xhandler.exporter ENABLE ROW LEVEL SECURITY;
CREATE POLICY domain_isolation ON xhandler.exporter USING ((domain_id = xhandler.current_domain()))
    WITH CHECK ((domain_id = xhandler.current_domain()));
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE xhandler.exporter TO xhandler_app;
CREATE TRIGGER exporter_drop_object_roles AFTER DELETE ON xhandler.exporter
    FOR EACH ROW EXECUTE FUNCTION xhandler.drop_object_roles('exporter');

ALTER TABLE xhandler.domain_export ADD COLUMN exporter_id uuid;
INSERT INTO xhandler.exporter (id, domain_id, name)
SELECT DISTINCT ON (domain_id) gen_random_uuid(), domain_id, 'exportaciones' FROM xhandler.domain_export;
UPDATE xhandler.domain_export e SET exporter_id = x.id FROM xhandler.exporter x WHERE x.domain_id = e.domain_id;
ALTER TABLE xhandler.domain_export ALTER COLUMN exporter_id SET NOT NULL;
ALTER TABLE xhandler.domain_export ADD CONSTRAINT domain_export_exporter_id_fkey FOREIGN KEY (exporter_id)
    REFERENCES xhandler.exporter(id) ON DELETE CASCADE;
GRANT DELETE ON TABLE xhandler.domain_export TO xhandler_app;
