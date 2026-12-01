-- Sending holds are a model of their own (V12): pulpcore's locked roles hold only their model's
-- permissions, so whoever sees a domain's companies (company_viewer or company_owner on the domain,
-- or globally) also gets sendinghold_viewer there, and keeps seeing whether its sending is paused.
-- Its permissions are synced at startup (PermissionSync); here it only needs to exist.
INSERT INTO xhandler.role (id, name, description, locked)
SELECT gen_random_uuid(), n, NULL, true
FROM unnest(ARRAY['xhandler.sendinghold_owner', 'xhandler.sendinghold_viewer']) AS n
ON CONFLICT (name) DO UPDATE SET locked = true;

INSERT INTO xhandler.user_role (id, user_id, role_id, domain_id)
SELECT gen_random_uuid(), a.user_id, v.id, a.domain_id
FROM xhandler.user_role a
JOIN xhandler.role r ON r.id = a.role_id AND r.name IN ('xhandler.company_viewer', 'xhandler.company_owner')
CROSS JOIN (SELECT id FROM xhandler.role WHERE name = 'xhandler.sendinghold_viewer') v
WHERE a.object_id IS NULL
ON CONFLICT DO NOTHING;

INSERT INTO xhandler.group_role (id, group_id, role_id, domain_id)
SELECT gen_random_uuid(), a.group_id, v.id, a.domain_id
FROM xhandler.group_role a
JOIN xhandler.role r ON r.id = a.role_id AND r.name IN ('xhandler.company_viewer', 'xhandler.company_owner')
CROSS JOIN (SELECT id FROM xhandler.role WHERE name = 'xhandler.sendinghold_viewer') v
WHERE a.object_id IS NULL
ON CONFLICT DO NOTHING;
