package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.models.ExporterProvider;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;
import java.util.UUID;

/**
 * Deletes an exporter and its exports' rows (DELETE on an exporter), asynchronously as pulpcore's
 * AsyncRemoveMixin. Their files become orphans, removed by the orphan cleanup.
 */
@ApplicationScoped
public class ExporterDeleteJob implements JobHandler {
    public static final String NAME = "exporters.delete";

    private final DomainAccess access;
    private final ExporterProvider exporters;

    public ExporterDeleteJob(DomainAccess access, ExporterProvider exporters) {
        this.access = access;
        this.exporters = exporters;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        UUID exporterId = context.uuidArg("exporter_id");
        return QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(context.domainId());
            if (exporters.get(exporterId).isEmpty()) {
                return Map.of("skipped", "exporter:" + exporterId);
            }
            exporters.delete(exporterId);
            return Map.of("deleted", "exporter:" + exporterId);
        });
    }
}
