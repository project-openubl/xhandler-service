-- pulpcore's default domain: every installation has one named 'default' (DESIGN.md §6). With
-- domains disabled (xhandler.domains.enabled=false) it is the only one; it can't be renamed or
-- deleted. A database that already has a domain of that name keeps it as the default.
INSERT INTO xhandler.domain (id, name, description, created_by)
VALUES (gen_random_uuid(), 'default', 'Dominio predeterminado', 'system')
ON CONFLICT ON CONSTRAINT domain_name_key DO NOTHING;
