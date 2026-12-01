-- pulpcore's RBAC (DESIGN.md §6): roles assigned globally, on a domain (permissions on the objects
-- inside it) or on one object (content_type + object_id), access policies stored in the database,
-- and the locked roles of each model. Replaces the four level-based domain roles and the iam roles.

-- The model each permission is about (pulp's permission content type): `domain`, `company`, …
ALTER TABLE xhandler.permission ADD COLUMN content_type text;

-- Model names without underscores, as pulp's content types (custom roles keep their permissions)
INSERT INTO xhandler.permission (codename, description)
SELECT replace(replace(codename, 'sender_domain', 'senderdomain'), 'email_suppression', 'emailsuppression'), description
FROM xhandler.permission WHERE codename LIKE '%sender_domain' OR codename LIKE '%email_suppression'
ON CONFLICT DO NOTHING;
UPDATE xhandler.role_permission
SET codename = replace(replace(codename, 'sender_domain', 'senderdomain'), 'email_suppression', 'emailsuppression')
WHERE codename LIKE '%sender_domain' OR codename LIKE '%email_suppression';

-- Object-level assignments, as pulp's UserRole/GroupRole.content_object
ALTER TABLE xhandler.user_role ADD COLUMN content_type text, ADD COLUMN object_id text;
ALTER TABLE xhandler.group_role ADD COLUMN content_type text, ADD COLUMN object_id text;
ALTER TABLE xhandler.user_role DROP CONSTRAINT user_role_user_id_role_id_domain_id_key;
ALTER TABLE xhandler.group_role DROP CONSTRAINT group_role_group_id_role_id_domain_id_key;
ALTER TABLE xhandler.user_role ADD CONSTRAINT user_role_unique
    UNIQUE NULLS NOT DISTINCT (user_id, role_id, content_type, object_id, domain_id);
ALTER TABLE xhandler.group_role ADD CONSTRAINT group_role_unique
    UNIQUE NULLS NOT DISTINCT (group_id, role_id, content_type, object_id, domain_id);
-- "Domain and content_object are mutually exclusive."
ALTER TABLE xhandler.user_role ADD CONSTRAINT user_role_object_or_domain
    CHECK ((object_id IS NULL) = (content_type IS NULL) AND (object_id IS NULL OR domain_id IS NULL));
ALTER TABLE xhandler.group_role ADD CONSTRAINT group_role_object_or_domain
    CHECK ((object_id IS NULL) = (content_type IS NULL) AND (object_id IS NULL OR domain_id IS NULL));
CREATE INDEX user_role_object ON xhandler.user_role (content_type, object_id) WHERE object_id IS NOT NULL;
CREATE INDEX group_role_object ON xhandler.group_role (content_type, object_id) WHERE object_id IS NOT NULL;

-- pulp's core.AccessPolicy: the default comes from code and is synced at startup unless customized
CREATE TABLE xhandler.access_policy (
    viewset_name text PRIMARY KEY,
    statements jsonb NOT NULL,
    creation_hooks jsonb NOT NULL DEFAULT '[]',
    queryset_scoping jsonb,
    customized boolean NOT NULL DEFAULT false,
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    updated_at timestamp with time zone NOT NULL DEFAULT now()
);
GRANT SELECT, INSERT, UPDATE, DELETE ON xhandler.access_policy TO xhandler_app;

-- Object-level assignments point at their object by id: drop them with it (pulp's generic
-- relations leave them dangling; here the object's deletion cleans them)
CREATE FUNCTION xhandler.drop_object_roles() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
BEGIN
    DELETE FROM user_role WHERE content_type = TG_ARGV[0] AND object_id = OLD.id::text;
    DELETE FROM group_role WHERE content_type = TG_ARGV[0] AND object_id = OLD.id::text;
    RETURN OLD;
END
$$;
CREATE TRIGGER domain_drop_object_roles AFTER DELETE ON xhandler.domain
    FOR EACH ROW EXECUTE FUNCTION xhandler.drop_object_roles('domain');
CREATE TRIGGER company_drop_object_roles AFTER DELETE ON xhandler.company
    FOR EACH ROW EXECUTE FUNCTION xhandler.drop_object_roles('company');
CREATE TRIGGER job_drop_object_roles AFTER DELETE ON xhandler.job
    FOR EACH ROW EXECUTE FUNCTION xhandler.drop_object_roles('task');
CREATE TRIGGER app_group_drop_object_roles AFTER DELETE ON xhandler.app_group
    FOR EACH ROW EXECUTE FUNCTION xhandler.drop_object_roles('group');

-- The domains a caller may see (pulp's domain list scoped by view_domain): all of them, or those
-- in p_ids. Domain rows are under row-level security, hence SECURITY DEFINER.
CREATE FUNCTION xhandler.visible_domains(p_all boolean, p_ids uuid[])
    RETURNS TABLE(id uuid, name text, description text, status text, labels jsonb, created_at timestamp with time zone,
                  updated_at timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.id, d.name, d.description, d.status, d.labels, d.created_at, d.updated_at FROM domain d
    WHERE d.status IN ('active', 'deleting') AND (p_all OR d.id = ANY(p_ids))
$$;
REVOKE ALL ON FUNCTION xhandler.visible_domains(boolean, uuid[]) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.visible_domains(boolean, uuid[]) TO xhandler_app;

-- The domain an object belongs to, for an assignment's content_object href (objects are under
-- row-level security); null when there is no such object
CREATE FUNCTION xhandler.object_domain_name(p_type text, p_id uuid) RETURNS text
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.name FROM domain d WHERE d.id = CASE p_type
        WHEN 'domain' THEN p_id
        WHEN 'company' THEN (SELECT c.domain_id FROM company c WHERE c.id = p_id AND c.deleted_at IS NULL)
        WHEN 'task' THEN (SELECT j.domain_id FROM job j WHERE j.id = p_id)
    END
$$;
REVOKE ALL ON FUNCTION xhandler.object_domain_name(text, uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.object_domain_name(text, uuid) TO xhandler_app;

-- A domain being deleted no longer resolves by name: its pages are gone at once (its members still
-- see it listed, marked, until the deletion task removes it)
CREATE OR REPLACE FUNCTION xhandler.domain_id_by_name(p_name text) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$ SELECT id FROM domain WHERE name = p_name AND deleted_at IS NULL AND status <> 'deleting' $$;

-- The per-user permission functions are replaced by the role checks in the application
DROP FUNCTION IF EXISTS xhandler.domains_of(uuid);
DROP FUNCTION IF EXISTS xhandler.domain_permissions(uuid, uuid);

-- The locked roles of each model, as pulp plugins' LOCKED_ROLES. Their permissions are synced at
-- startup (PermissionSync); here they only need to exist for the assignments below.
INSERT INTO xhandler.role (id, name, description, locked)
SELECT gen_random_uuid(), n, NULL, true
FROM unnest(ARRAY[
    'xhandler.domain_creator', 'xhandler.domain_owner', 'xhandler.domain_viewer',
    'xhandler.company_creator', 'xhandler.company_owner', 'xhandler.company_viewer',
    'xhandler.document_owner', 'xhandler.document_viewer', 'xhandler.draft_owner', 'xhandler.draft_viewer',
    'xhandler.report_owner', 'xhandler.report_viewer', 'xhandler.reception_owner', 'xhandler.reception_viewer',
    'xhandler.sire_owner', 'xhandler.sire_viewer', 'xhandler.catalog_owner', 'xhandler.catalog_viewer',
    'xhandler.webhook_owner', 'xhandler.webhook_viewer', 'xhandler.senderdomain_owner',
    'xhandler.senderdomain_viewer', 'xhandler.emailsuppression_owner', 'xhandler.emailsuppression_viewer',
    'xhandler.notification_owner', 'xhandler.notification_viewer',
    'xhandler.task_owner', 'xhandler.task_viewer', 'xhandler.task_user_dispatcher',
    'xhandler.group_creator', 'xhandler.group_owner', 'xhandler.group_viewer'
]) AS n
ON CONFLICT (name) DO UPDATE SET locked = true;

-- Map the old level-based roles onto pulp-style ones (DESIGN.md §6):
--   domain_owner on D    → domain_owner on the Domain object D, plus on D: company_creator and every
--                          <model>_owner (company, document, draft, report, reception, sire, catalog,
--                          webhook, senderdomain, emailsuppression, notification, task)
--   domain_admin on D    → domain_viewer on the Domain object D, plus the same roles on D
--   domain_operator on D → domain_viewer on D, plus on D: document, draft, report, reception, sire,
--                          catalog, task owners and company, webhook, senderdomain,
--                          emailsuppression, notification viewers
--   domain_viewer on D   → domain_viewer on D, plus every <model>_viewer on D
--   a global assignment (no domain) maps to the same roles, globally
--   iam_admin, iam_viewer → dropped: users, roles and assignments are superuser-only (pulp)
DO $$
DECLARE
    owners text[] := ARRAY['company_creator', 'company_owner', 'document_owner', 'draft_owner', 'report_owner',
        'reception_owner', 'sire_owner', 'catalog_owner', 'webhook_owner', 'senderdomain_owner',
        'emailsuppression_owner', 'notification_owner', 'task_owner'];
    operators text[] := ARRAY['document_owner', 'draft_owner', 'report_owner', 'reception_owner', 'sire_owner',
        'catalog_owner', 'task_owner', 'company_viewer', 'webhook_viewer', 'senderdomain_viewer',
        'emailsuppression_viewer', 'notification_viewer'];
    viewers text[] := ARRAY['company_viewer', 'document_viewer', 'draft_viewer', 'report_viewer', 'reception_viewer',
        'sire_viewer', 'catalog_viewer', 'webhook_viewer', 'senderdomain_viewer', 'emailsuppression_viewer',
        'notification_viewer', 'task_viewer'];
    m record;
    t text;
    old_role text;
    obj_role text;
    inside text[];
BEGIN
    FOREACH t IN ARRAY ARRAY['user_role', 'group_role'] LOOP
        FOREACH old_role IN ARRAY ARRAY['xhandler.domain_owner', 'xhandler.domain_admin', 'xhandler.domain_operator',
                                         'xhandler.domain_viewer'] LOOP
            obj_role := CASE old_role WHEN 'xhandler.domain_owner' THEN 'xhandler.domain_owner' ELSE 'xhandler.domain_viewer' END;
            inside := CASE old_role WHEN 'xhandler.domain_operator' THEN operators
                                    WHEN 'xhandler.domain_viewer' THEN viewers ELSE owners END;
            FOR m IN EXECUTE format(
                    'SELECT a.id, a.%1$s AS principal, a.domain_id FROM xhandler.%2$s a JOIN xhandler.role r ON r.id = a.role_id
                     WHERE r.name = $1 AND a.object_id IS NULL',
                    CASE t WHEN 'user_role' THEN 'user_id' ELSE 'group_id' END, t) USING old_role LOOP
                -- the role on the domain object (or globally)
                IF m.domain_id IS NOT NULL THEN
                    EXECUTE format('INSERT INTO xhandler.%1$s (id, %2$s, role_id, content_type, object_id, domain_id)
                                    SELECT gen_random_uuid(), $1, r.id, ''domain'', $2::text, NULL FROM xhandler.role r WHERE r.name = $3
                                    ON CONFLICT DO NOTHING',
                        t, CASE t WHEN 'user_role' THEN 'user_id' ELSE 'group_id' END) USING m.principal, m.domain_id, obj_role;
                ELSE
                    EXECUTE format('INSERT INTO xhandler.%1$s (id, %2$s, role_id) SELECT gen_random_uuid(), $1, r.id
                                    FROM xhandler.role r WHERE r.name = $2 ON CONFLICT DO NOTHING',
                        t, CASE t WHEN 'user_role' THEN 'user_id' ELSE 'group_id' END) USING m.principal, obj_role;
                END IF;
                -- the roles on the objects inside the domain (or globally)
                EXECUTE format('INSERT INTO xhandler.%1$s (id, %2$s, role_id, domain_id)
                                SELECT gen_random_uuid(), $1, r.id, $2 FROM xhandler.role r WHERE r.name = ANY($3)
                                ON CONFLICT DO NOTHING',
                    t, CASE t WHEN 'user_role' THEN 'user_id' ELSE 'group_id' END)
                    USING m.principal, m.domain_id, (SELECT array_agg('xhandler.' || x) FROM unnest(inside) x);
                IF old_role <> 'xhandler.domain_owner' AND old_role <> 'xhandler.domain_viewer' THEN
                    EXECUTE format('DELETE FROM xhandler.%I WHERE id = $1', t) USING m.id;
                END IF;
            END LOOP;
        END LOOP;
        -- domain_owner and domain_viewer keep their name but now act on the Domain object only
        EXECUTE format('DELETE FROM xhandler.%I a USING xhandler.role r WHERE r.id = a.role_id AND a.object_id IS NULL
                        AND a.domain_id IS NOT NULL AND r.name IN (''xhandler.domain_owner'', ''xhandler.domain_viewer'')', t);
    END LOOP;
END
$$;

DELETE FROM xhandler.role WHERE name IN ('xhandler.domain_admin', 'xhandler.domain_operator',
                                          'xhandler.iam_admin', 'xhandler.iam_viewer');
