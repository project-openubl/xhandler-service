package io.github.projectopenubl.xhandler.security.policy;

import io.github.projectopenubl.xhandler.models.AccessPolicyProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jboss.logging.Logger;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The access policies in force: {@link DefaultAccessPolicies} synced into {@code access_policy} at
 * startup unless customized (pulpcore's post-migrate access-policy sync), then read from the
 * database, refreshed every few seconds so a customization reaches every pod.
 */
@ApplicationScoped
public class AccessPolicyStore {

    private static final Logger LOG = Logger.getLogger(AccessPolicyStore.class);
    private static final Duration TTL = Duration.ofSeconds(10);
    private static final JsonMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    private final AccessPolicyProvider provider;
    private volatile Map<String, AccessPolicy> cache = Map.of();
    private volatile Instant loadedAt = Instant.EPOCH;

    public AccessPolicyStore(AccessPolicyProvider provider) {
        this.provider = provider;
    }

    void onStart(@Observes StartupEvent event) {
        QuarkusTransaction.requiringNew().run(() -> {
            provider.lock();
            DefaultAccessPolicies.policies().forEach((name, policy) -> {
                if (provider.syncDefault(name, write(policy.statements()), write(policy.creationHooks()), write(policy.querysetScoping()))) {
                    LOG.infof("access policy %s synced", name);
                }
            });
        });
        loadedAt = Instant.EPOCH;
    }

    /** The policy of a viewset; its default when the table doesn't have it yet. */
    public AccessPolicy policy(String viewset) {
        if (Instant.now().isAfter(loadedAt.plus(TTL))) {
            reload();
        }
        AccessPolicy policy = cache.get(viewset);
        return policy != null ? policy : DefaultAccessPolicies.policies().getOrDefault(viewset, AccessPolicy.ADMIN_ONLY);
    }

    private synchronized void reload() {
        Map<String, AccessPolicy> loaded = new HashMap<>();
        for (AccessPolicyProvider.PolicyRow row : QuarkusTransaction.joiningExisting().call(provider::getPolicies)) {
            loaded.put(row.viewsetName(), new AccessPolicy(
                    read(row.statements(), new TypeReference<List<AccessPolicy.Statement>>() {}),
                    read(row.creationHooks(), new TypeReference<List<AccessPolicy.CreationHook>>() {}),
                    row.querysetScoping() == null ? null : read(row.querysetScoping(), new TypeReference<Map<String, String>>() {})));
        }
        cache = Map.copyOf(loaded);
        loadedAt = Instant.now();
    }

    /** Drops the cached policies, so the next check reads the table (after an administrator changed one). */
    public void invalidate() {
        loadedAt = Instant.EPOCH;
    }

    /** JSON text of a policy part, as stored. */
    public static String toJson(Object value) {
        return write(value);
    }

    /** A stored policy part read back as {@code type}. */
    public static <T> T fromJson(String json, TypeReference<T> type) {
        return read(json, type);
    }

    private static String write(Object value) {
        try {
            return value == null ? null : JSON.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> T read(String json, TypeReference<T> type) {
        try {
            return JSON.readValue(json, type);
        } catch (JacksonException e) {
            throw new IllegalStateException("invalid access policy: " + json, e);
        }
    }
}
