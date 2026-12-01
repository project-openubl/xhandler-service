package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.keys.SecretBox;
import io.github.projectopenubl.xhandler.models.DomainStorageProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaDomainStorageProvider implements DomainStorageProvider {

    private static final JsonMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    private final EntityManager em;

    public JpaDomainStorageProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public Routing getRouting(UUID domainId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT slot, storage_class, CAST(settings AS text), ciphertext, wrapped_data_key, master_key_id, redirect_to_object_storage
                        FROM xhandler.domain_storage_of(:d)""")
                .setParameter("d", domainId).getResultList();
        if (rows.isEmpty()) {
            return new Routing(Optional.empty(), true, false);
        }
        Object[] r = rows.get(0);
        return new Routing(r[0] == null ? Optional.empty() : Optional.of(stored(r)), (Boolean) r[6], true);
    }

    @Override
    public Optional<Stored> get() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT slot, storage_class, CAST(settings AS text), ciphertext, wrapped_data_key, master_key_id
                        FROM xhandler.domain_storage""").getResultList();
        return rows.stream().findFirst().map(JpaDomainStorageProvider::stored);
    }

    @Override
    public void put(UUID domainId, Stored stored) {
        SecretBox.Sealed sealed = stored.secret().orElse(null);
        em.createNativeStatement("""
                        INSERT INTO xhandler.domain_storage (domain_id, slot, storage_class, settings, ciphertext, wrapped_data_key, master_key_id)
                        VALUES (:d, 'current', :class, CAST(:settings AS jsonb), :ct, :wk, :mk)
                        ON CONFLICT (domain_id, slot) DO UPDATE SET storage_class = EXCLUDED.storage_class, settings = EXCLUDED.settings,
                            ciphertext = EXCLUDED.ciphertext, wrapped_data_key = EXCLUDED.wrapped_data_key,
                            master_key_id = EXCLUDED.master_key_id, updated_at = now()""")
                .setParameter("d", domainId).setParameter("class", stored.storageClass())
                .setParameter("settings", JSON.writeValueAsString(stored.settings()))
                .setParameter("ct", sealed == null ? null : sealed.ciphertext())
                .setParameter("wk", sealed == null ? null : sealed.wrappedDataKey())
                .setParameter("mk", sealed == null ? null : sealed.masterKeyId())
                .execute();
    }

    @Override
    public void delete() {
        em.createNativeStatement("DELETE FROM xhandler.domain_storage").execute();
    }

    @Override
    public Optional<Stored> getToRewrapForUpdate(String currentMasterKeyId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT slot, storage_class, CAST(settings AS text), ciphertext, wrapped_data_key, master_key_id
                        FROM xhandler.domain_storage WHERE master_key_id IS NOT NULL AND master_key_id <> :m FOR UPDATE""")
                .setParameter("m", currentMasterKeyId).getResultList();
        return rows.stream().findFirst().map(JpaDomainStorageProvider::stored);
    }

    @Override
    public void setSecret(SecretBox.Sealed sealed) {
        em.createNativeStatement("""
                        UPDATE xhandler.domain_storage SET ciphertext = :ct, wrapped_data_key = :wk, master_key_id = :mk, updated_at = now()""")
                .setParameter("ct", sealed.ciphertext()).setParameter("wk", sealed.wrappedDataKey()).setParameter("mk", sealed.masterKeyId())
                .execute();
    }

    private static Stored stored(Object[] r) {
        Map<String, Object> settings = r[2] == null ? Map.of()
                : JSON.readValue((String) r[2], new TypeReference<LinkedHashMap<String, Object>>() {});
        Optional<SecretBox.Sealed> secret = r[3] == null ? Optional.empty()
                : Optional.of(new SecretBox.Sealed((byte[]) r[3], (byte[]) r[4], (String) r[5]));
        return new Stored((String) r[1], settings, secret);
    }
}
