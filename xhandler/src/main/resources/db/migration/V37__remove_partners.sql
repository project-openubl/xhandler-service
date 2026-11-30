-- The hierarchy is Tenant → Company (DESIGN.md §1.2): no partners above tenants, no partner
-- members, no partner branding. Access to a tenant comes from its own members only (§6).

-- Partner functions
DROP FUNCTION xhandler.partner_role(uuid, text, text);
DROP FUNCTION xhandler.partners_of(text, text);
DROP FUNCTION xhandler.partner_tenants(uuid);
DROP FUNCTION xhandler.create_partner_tenant(uuid, uuid, text, text, text, text);
DROP FUNCTION xhandler.tenant_partner(uuid);
DROP FUNCTION xhandler.create_partner(uuid, text);
DROP FUNCTION xhandler.set_partner_member(uuid, text, text, text);
DROP FUNCTION xhandler.remove_partner_member(uuid, text, text);
DROP FUNCTION xhandler.set_partner_branding(uuid, jsonb);
DROP FUNCTION xhandler.set_partner_logo(uuid, text);
DROP FUNCTION xhandler.admin_partners();

-- Tenants of the whole platform for the console (V31's definition without the partner columns)
DROP FUNCTION xhandler.admin_tenants(text, int, int);
CREATE FUNCTION xhandler.admin_tenants(p_q text, p_limit int, p_offset int)
    RETURNS TABLE (id uuid, name text, status text, created_by text,
                   created_at timestamptz, sending_paused boolean, audit_hold boolean, archive_plan boolean,
                   delete_after timestamptz, companies bigint)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = xhandler, pg_temp
AS $$
    SELECT t.id, t.name, t.status, t.created_by, t.created_at,
           t.sending_paused, t.audit_hold, t.archive_plan, t.delete_after,
           (SELECT count(*) FROM company c WHERE c.tenant_id = t.id AND c.deleted_at IS NULL)
    FROM tenant t
    WHERE t.deleted_at IS NULL
      AND (p_q IS NULL OR p_q = '' OR t.name ILIKE '%' || p_q || '%' OR CAST(t.id AS text) LIKE lower(p_q) || '%')
    ORDER BY t.created_at DESC, t.id
    LIMIT p_limit OFFSET p_offset
$$;
REVOKE ALL ON FUNCTION xhandler.admin_tenants(text, int, int) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION xhandler.admin_tenants(text, int, int) TO xhandler_app;

-- Partner data
ALTER TABLE xhandler.tenant DROP COLUMN partner_id;
DROP TABLE xhandler.partner_member;
DROP TABLE xhandler.partner;
