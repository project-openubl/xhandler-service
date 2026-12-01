-- Jobs become pulpcore's tasks (DESIGN.md §10). The table keeps its name (an internal name: every
-- queue function reads it); what changes is what pulp's Task needs:
--  * every task belongs to a domain: platform work runs in the default domain, as pulp's system tasks;
--  * reserved resources are pulp's: model resources are PRNs (prn:xhandler.<model>:<uuid>), a
--    "shared:" prefix marks a shared reservation, and every task takes its domain's PRN as an
--    implicit shared resource unless it reserves the domain exclusively (tasking/tasks.py);
--  * pulp's 'skipped' state, the parent task and the dispatcher (for its task_user_dispatcher role).

ALTER TABLE xhandler.job DROP CONSTRAINT job_state_check;
ALTER TABLE xhandler.job ADD CONSTRAINT job_state_check CHECK ((state = ANY (ARRAY['waiting'::text, 'skipped'::text, 'running'::text,
    'completed'::text, 'failed'::text, 'canceling'::text, 'canceled'::text])));

ALTER TABLE xhandler.job ADD COLUMN parent_task_id uuid REFERENCES xhandler.job(id) ON DELETE SET NULL;
ALTER TABLE xhandler.job ADD COLUMN created_by uuid;

-- Model resources as PRNs
UPDATE xhandler.job SET reserved_resources = ARRAY(
    SELECT CASE
        WHEN r LIKE 'domain:%' THEN 'prn:xhandler.domain:' || substr(r, 8)
        WHEN r LIKE 'company:%' THEN 'prn:xhandler.company:' || substr(r, 9)
        ELSE r END
    FROM unnest(reserved_resources) r);

-- Platform jobs move to the default domain
UPDATE xhandler.job SET domain_id = (SELECT id FROM xhandler.domain WHERE name = 'default') WHERE domain_id IS NULL;
ALTER TABLE xhandler.job ALTER COLUMN domain_id SET NOT NULL;

-- Every task in a domain shares its domain (pulp's implicit domain lock): a task exclusive on a
-- domain (delete, migrate) waits for the domain's other tasks and blocks new ones.
CREATE FUNCTION xhandler.task_defaults() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    v_prn text;
BEGIN
    IF NEW.domain_id IS NULL THEN
        SELECT id INTO NEW.domain_id FROM domain WHERE name = 'default';
    END IF;
    v_prn := 'prn:xhandler.domain:' || NEW.domain_id;
    IF NOT (v_prn = ANY (NEW.reserved_resources)) AND NOT (('shared:' || v_prn) = ANY (NEW.reserved_resources)) THEN
        NEW.reserved_resources := NEW.reserved_resources || ('shared:' || v_prn);
    END IF;
    RETURN NEW;
END
$$;

-- On update too: an ORM writing the row back must not drop the implicit reservation
CREATE TRIGGER task_defaults BEFORE INSERT OR UPDATE OF reserved_resources, domain_id ON xhandler.job FOR EACH ROW EXECUTE FUNCTION xhandler.task_defaults();

UPDATE xhandler.job SET reserved_resources = reserved_resources || ('shared:prn:xhandler.domain:' || domain_id)
WHERE state IN ('waiting', 'running', 'canceling')
  AND NOT (('prn:xhandler.domain:' || domain_id) = ANY (reserved_resources))
  AND NOT (('shared:prn:xhandler.domain:' || domain_id) = ANY (reserved_resources));

-- Shared and exclusive reservations, as pulp's unblocking: an exclusive resource waits for every
-- holder; a shared one only for exclusive holders. A blocked task still reserves its resources for
-- the tasks behind it, so each resource keeps its queue order.
CREATE OR REPLACE FUNCTION xhandler.unblock_jobs() RETURNS integer
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
DECLARE
    taken_ex text[];
    taken_sh text[];
    ex       text[];
    sh       text[];
    slots    jsonb;
    j        record;
    used     int;
    marked   int := 0;
BEGIN
    SELECT coalesce(array_agg(r) FILTER (WHERE r NOT LIKE 'shared:%'), '{}'),
           coalesce(array_agg(substr(r, 8)) FILTER (WHERE r LIKE 'shared:%'), '{}')
    INTO taken_ex, taken_sh
    FROM job, unnest(reserved_resources) r WHERE state IN ('running', 'canceling');
    SELECT coalesce(jsonb_object_agg(credential_key, n), '{}') INTO slots FROM (
        SELECT credential_key, count(*) n FROM job
        WHERE credential_key IS NOT NULL
          AND (state IN ('running', 'canceling') OR (state = 'waiting' AND unblocked_at IS NOT NULL))
        GROUP BY credential_key) s;

    FOR j IN SELECT id, reserved_resources, credential_key, credential_slots, unblocked_at
             FROM job WHERE state = 'waiting' AND run_at <= now() ORDER BY seq
    LOOP
        ex := ARRAY(SELECT r FROM unnest(j.reserved_resources) r WHERE r NOT LIKE 'shared:%');
        sh := ARRAY(SELECT substr(r, 8) FROM unnest(j.reserved_resources) r WHERE r LIKE 'shared:%');
        IF j.unblocked_at IS NOT NULL THEN
            taken_ex := taken_ex || ex;
            taken_sh := taken_sh || sh;
            CONTINUE;
        END IF;
        IF ex && taken_ex OR ex && taken_sh OR sh && taken_ex THEN
            taken_ex := taken_ex || ex;
            taken_sh := taken_sh || sh;
            CONTINUE;
        END IF;
        IF j.credential_key IS NOT NULL AND j.credential_slots IS NOT NULL THEN
            used := coalesce((slots ->> j.credential_key)::int, 0);
            IF used >= j.credential_slots THEN
                taken_ex := taken_ex || ex;
                taken_sh := taken_sh || sh;
                CONTINUE;
            END IF;
            slots := slots || jsonb_build_object(j.credential_key, used + 1);
        END IF;
        UPDATE job SET unblocked_at = now(), updated_at = now() WHERE id = j.id;
        taken_ex := taken_ex || ex;
        taken_sh := taken_sh || sh;
        marked := marked + 1;
    END LOOP;
    RETURN marked;
END
$$;

-- pulpcore's task permissions (core.view_task, core.change_task, core.delete_task); custom roles keep theirs
INSERT INTO xhandler.permission (codename, description) VALUES
    ('xhandler.view_task', 'Ver las tareas.'),
    ('xhandler.change_task', 'Cancelar tareas.'),
    ('xhandler.delete_task', 'Eliminar tareas terminadas.')
ON CONFLICT (codename) DO NOTHING;
UPDATE xhandler.role_permission SET codename = 'xhandler.view_task' WHERE codename = 'xhandler.view_job'
    AND NOT EXISTS (SELECT 1 FROM xhandler.role_permission o WHERE o.role_id = role_permission.role_id AND o.codename = 'xhandler.view_task');
UPDATE xhandler.role_permission SET codename = 'xhandler.change_task' WHERE codename = 'xhandler.cancel_job'
    AND NOT EXISTS (SELECT 1 FROM xhandler.role_permission o WHERE o.role_id = role_permission.role_id AND o.codename = 'xhandler.change_task');
DELETE FROM xhandler.permission WHERE codename IN ('xhandler.view_job', 'xhandler.cancel_job');

-- pulp's DELETE /tasks/{id}/ and POST /tasks/purge/ (row-level security keeps them in the domain)
GRANT DELETE ON TABLE xhandler.job TO xhandler_app;

-- pulp dispatches a task in the request's domain, which may not be the domain the request works
-- on (DELETE …/domains/{name}/ from the default domain): the insert can't go through row-level
-- security of the open domain.
CREATE FUNCTION xhandler.dispatch_task(p_id uuid, p_domain uuid, p_name text, p_priority smallint, p_args jsonb, p_resources text[],
        p_correlation text, p_created_by uuid) RETURNS void
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    INSERT INTO job (id, domain_id, name, priority_class, args, reserved_resources, correlation_id, created_by)
    VALUES (p_id, p_domain, p_name, p_priority, p_args, p_resources, p_correlation, p_created_by);
    SELECT pg_notify('xhandler_job_wakeup', '');
$$;
REVOKE ALL ON FUNCTION xhandler.dispatch_task(uuid, uuid, text, smallint, jsonb, text[], text, uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.dispatch_task(uuid, uuid, text, smallint, jsonb, text[], text, uuid) TO xhandler_app;

-- A task's dispatcher may read and cancel it in any domain (pulp's task_user_dispatcher role, which
-- the RBAC phase turns into an object role): the task, read across domains.
CREATE FUNCTION xhandler.dispatched_task(p_id uuid, p_user uuid) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT domain_id FROM job WHERE id = p_id AND created_by = p_user $$;
REVOKE ALL ON FUNCTION xhandler.dispatched_task(uuid, uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.dispatched_task(uuid, uuid) TO xhandler_app;
