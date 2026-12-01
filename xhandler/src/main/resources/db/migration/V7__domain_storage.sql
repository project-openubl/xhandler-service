-- Per-domain storage, as pulpcore's Domain.storage_class/storage_settings (DESIGN.md §6). A domain
-- without a 'current' row uses the installation's storage (pulp's default domain uses STORAGES).
-- A 'target' row exists only while a migrate job moves the domain's files (pulp's migrate): new
-- files go there and reads fall back to the current storage until the switch. Secrets (the S3
-- keys) are sealed with the SecretBox (envelope encryption); settings hold only what isn't secret.
ALTER TABLE xhandler.domain ADD COLUMN redirect_to_object_storage boolean NOT NULL DEFAULT true;

CREATE TABLE xhandler.domain_storage (
    domain_id uuid NOT NULL REFERENCES xhandler.domain(id),
    slot text NOT NULL,
    storage_class text NOT NULL,
    settings jsonb NOT NULL DEFAULT '{}'::jsonb,
    ciphertext bytea,
    wrapped_data_key bytea,
    master_key_id text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT domain_storage_pkey PRIMARY KEY (domain_id, slot),
    CONSTRAINT domain_storage_slot_check CHECK (slot IN ('current', 'target')),
    CONSTRAINT domain_storage_class_check CHECK (storage_class IN ('s3', 'default')),
    -- Only a migration target may be the installation's storage; 'current' absent means it
    CONSTRAINT domain_storage_current_s3 CHECK (slot = 'target' OR storage_class = 's3'),
    CONSTRAINT domain_storage_sealed CHECK ((ciphertext IS NULL) = (wrapped_data_key IS NULL) AND (ciphertext IS NULL) = (master_key_id IS NULL))
);

ALTER TABLE xhandler.domain_storage ENABLE ROW LEVEL SECURITY;
CREATE POLICY domain_isolation ON xhandler.domain_storage
    USING ((domain_id = xhandler.current_domain())) WITH CHECK ((domain_id = xhandler.current_domain()));
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE xhandler.domain_storage TO xhandler_app;

-- The file router reads any domain's storage, outside that domain's context (row-level security)
CREATE FUNCTION xhandler.domain_storage_of(p_domain uuid)
    RETURNS TABLE(slot text, storage_class text, settings jsonb, ciphertext bytea, wrapped_data_key bytea, master_key_id text,
                  redirect_to_object_storage boolean, updated_at timestamp with time zone)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path TO 'xhandler', 'pg_temp'
    AS $$
    SELECT s.slot, s.storage_class, s.settings, s.ciphertext, s.wrapped_data_key, s.master_key_id, d.redirect_to_object_storage, s.updated_at
    FROM domain d LEFT JOIN domain_storage s ON s.domain_id = d.id
    WHERE d.id = p_domain
$$;

REVOKE ALL ON FUNCTION xhandler.domain_storage_of(p_domain uuid) FROM PUBLIC;
GRANT ALL ON FUNCTION xhandler.domain_storage_of(p_domain uuid) TO xhandler_app;
