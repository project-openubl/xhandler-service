package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.keys.SecretBox;
import io.github.projectopenubl.xhandler.models.DomainStorageProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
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
        Optional<Slot> current = Optional.empty();
        Optional<Slot> target = Optional.empty();
        boolean redirect = true;
        for (Object[] r : rows) {
            redirect = (Boolean) r[6];
            if (r[0] == null) {
                continue;
            }
            Slot slot = slot(r);
            if (CURRENT.equals(slot.slot())) {
                current = Optional.of(slot);
            } else {
                target = Optional.of(slot);
            }
        }
        return new Routing(current, target, redirect, !rows.isEmpty());
    }

    @Override
    public Optional<Slot> getSlot(String slot) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT slot, storage_class, CAST(settings AS text), ciphertext, wrapped_data_key, master_key_id
                        FROM xhandler.domain_storage WHERE slot = :s""")
                .setParameter("s", slot).getResultList();
        return rows.stream().findFirst().map(JpaDomainStorageProvider::slot);
    }

    @Override
    public void putSlot(UUID domainId, Slot slot) {
        SecretBox.Sealed sealed = slot.secret().orElse(null);
        em.createNativeStatement("""
                        INSERT INTO xhandler.domain_storage (domain_id, slot, storage_class, settings, ciphertext, wrapped_data_key, master_key_id)
                        VALUES (:d, :slot, :class, CAST(:settings AS jsonb), :ct, :wk, :mk)
                        ON CONFLICT (domain_id, slot) DO UPDATE SET storage_class = EXCLUDED.storage_class, settings = EXCLUDED.settings,
                            ciphertext = EXCLUDED.ciphertext, wrapped_data_key = EXCLUDED.wrapped_data_key,
                            master_key_id = EXCLUDED.master_key_id, updated_at = now()""")
                .setParameter("d", domainId).setParameter("slot", slot.slot()).setParameter("class", slot.storageClass())
                .setParameter("settings", JSON.writeValueAsString(slot.settings()))
                .setParameter("ct", sealed == null ? null : sealed.ciphertext())
                .setParameter("wk", sealed == null ? null : sealed.wrappedDataKey())
                .setParameter("mk", sealed == null ? null : sealed.masterKeyId())
                .execute();
    }

    @Override
    public void deleteSlot(String slot) {
        em.createNativeStatement("DELETE FROM xhandler.domain_storage WHERE slot = :s").setParameter("s", slot).execute();
    }

    @Override
    public void promoteTarget() {
        em.createNativeStatement("DELETE FROM xhandler.domain_storage WHERE slot = 'current'").execute();
        em.createNativeStatement("DELETE FROM xhandler.domain_storage WHERE slot = 'target' AND storage_class = 'default'").execute();
        em.createNativeStatement("UPDATE xhandler.domain_storage SET slot = 'current', updated_at = now() WHERE slot = 'target'").execute();
    }

    @Override
    public List<Slot> getSlotsToRewrapForUpdate(String currentMasterKeyId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT slot, storage_class, CAST(settings AS text), ciphertext, wrapped_data_key, master_key_id
                        FROM xhandler.domain_storage WHERE master_key_id IS NOT NULL AND master_key_id <> :m FOR UPDATE""")
                .setParameter("m", currentMasterKeyId).getResultList();
        List<Slot> slots = new ArrayList<>();
        rows.forEach(r -> slots.add(slot(r)));
        return slots;
    }

    @Override
    public void setSlotSecret(String slot, SecretBox.Sealed sealed) {
        em.createNativeStatement("""
                        UPDATE xhandler.domain_storage SET ciphertext = :ct, wrapped_data_key = :wk, master_key_id = :mk, updated_at = now()
                        WHERE slot = :s""")
                .setParameter("ct", sealed.ciphertext()).setParameter("wk", sealed.wrappedDataKey()).setParameter("mk", sealed.masterKeyId())
                .setParameter("s", slot).execute();
    }

    private static Slot slot(Object[] r) {
        Map<String, String> settings = r[2] == null ? Map.of()
                : JSON.readValue((String) r[2], new TypeReference<LinkedHashMap<String, String>>() {});
        Optional<SecretBox.Sealed> secret = r[3] == null ? Optional.empty()
                : Optional.of(new SecretBox.Sealed((byte[]) r[3], (byte[]) r[4], (String) r[5]));
        return new Slot((String) r[0], (String) r[1], settings, secret);
    }
}
