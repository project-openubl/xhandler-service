-- A domain deleted on request (DELETE /domains/{domain}, as pulpcore) is 'deleting' until the
-- domains.exit-deletion job removes its data; its members still see it, marked, meanwhile.
ALTER TABLE xhandler.domain DROP CONSTRAINT domain_status_check;
ALTER TABLE xhandler.domain ADD CONSTRAINT domain_status_check
    CHECK ((status = ANY (ARRAY['active'::text, 'suspended'::text, 'exited'::text, 'deleting'::text])));

-- The return type gains the status: drop and recreate
DROP FUNCTION xhandler.domains_of(p_user uuid);

CREATE FUNCTION xhandler.domains_of(p_user uuid) RETURNS TABLE(id uuid, name text, description text, status text, permissions text[])
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT d.id, d.name, d.description, d.status, array_agg(DISTINCT rp.codename ORDER BY rp.codename)
    FROM app_user u
    JOIN (SELECT ur.role_id, ur.domain_id FROM user_role ur WHERE ur.user_id = p_user
          UNION ALL
          SELECT gr.role_id, gr.domain_id FROM group_role gr JOIN group_user gu ON gu.group_id = gr.group_id
          WHERE gu.user_id = p_user) a ON true
    JOIN domain d ON a.domain_id = d.id OR a.domain_id IS NULL
    JOIN role_permission rp ON rp.role_id = a.role_id
    WHERE u.id = p_user AND u.is_active AND d.deleted_at IS NULL AND d.status IN ('active', 'deleting')
    GROUP BY d.id, d.name, d.description, d.status, d.created_at
    ORDER BY d.created_at, d.id
$$;

REVOKE ALL ON FUNCTION xhandler.domains_of(p_user uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domains_of(p_user uuid) TO xhandler_app;
