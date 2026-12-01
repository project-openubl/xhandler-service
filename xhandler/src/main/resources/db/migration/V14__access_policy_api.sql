-- pulpcore's AccessPolicy API (viewsets/access_policy.py) addresses policies by pk: an id for each
-- row, kept stable across the startup sync.
ALTER TABLE xhandler.access_policy ADD COLUMN id uuid NOT NULL DEFAULT gen_random_uuid();
ALTER TABLE xhandler.access_policy ADD CONSTRAINT access_policy_id_key UNIQUE (id);
