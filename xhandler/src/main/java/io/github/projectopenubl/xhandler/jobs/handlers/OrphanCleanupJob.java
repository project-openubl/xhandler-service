package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * pulpcore's orphan_cleanup task (tasks/orphan.py) for files: deletes every file under the task's
 * domain prefix that no row references ({@code domain_file_refs}) and that was stored longer ago
 * than the protection time ({@code orphan_protection_time} minutes, else
 * {@code xhandler.orphans.protection-time}, 1440 like pulp's ORPHAN_PROTECTION_TIME). A file whose
 * age the store can't tell is kept.
 */
@ApplicationScoped
public class OrphanCleanupJob implements JobHandler {
    public static final String NAME = "orphans.cleanup";

    private final DomainExitProvider exits;
    private final FileStore files;
    private final long defaultProtectionMinutes;

    public OrphanCleanupJob(DomainExitProvider exits, FileStore files,
            @ConfigProperty(name = "xhandler.orphans.protection-time", defaultValue = "1440") long defaultProtectionMinutes) {
        this.exits = exits;
        this.files = files;
        this.defaultProtectionMinutes = defaultProtectionMinutes;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        UUID domainId = context.domainId();
        long minutes = context.args().hasNonNull("orphan_protection_time") ? context.args().get("orphan_protection_time").asLong()
                : defaultProtectionMinutes;
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(minutes));
        Set<String> referenced = new HashSet<>(QuarkusTransaction.requiringNew().call(() -> exits.getDomainFileRefs(domainId)));
        int deleted = 0;
        int kept = 0;
        for (String key : files.list(FileStore.keyOf(domainId, ""))) {
            if (referenced.contains(key)) {
                continue;
            }
            Optional<Instant> stored = files.lastModified(key);
            if (stored.isEmpty() || stored.get().isAfter(cutoff)) {
                kept++;
                continue;
            }
            files.delete(key);
            deleted++;
        }
        Logger.getLogger("xhandler.audit.platform").infof("orphan cleanup of domain %s deleted %d files (%d unreferenced kept)", domainId,
                deleted, kept);
        return Map.of("deleted", deleted, "kept", kept);
    }
}
