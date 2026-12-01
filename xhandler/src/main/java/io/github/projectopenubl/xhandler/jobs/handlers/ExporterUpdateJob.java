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
 * Renames an exporter (PUT/PATCH on an exporter), asynchronously as pulpcore's AsyncUpdateMixin:
 * the request validated the name and reserved the exporter.
 */
@ApplicationScoped
public class ExporterUpdateJob implements JobHandler {
    public static final String NAME = "exporters.update";

    private final DomainAccess access;
    private final ExporterProvider exporters;

    public ExporterUpdateJob(DomainAccess access, ExporterProvider exporters) {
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
        String name = context.args().get("name").asString();
        return QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(context.domainId());
            if (exporters.get(exporterId).isEmpty()) {
                return Map.of("skipped", "exporter:" + exporterId);
            }
            if (!exporters.rename(exporterId, name)) {
                throw new IllegalStateException("exporter name " + name + " was taken meanwhile");
            }
            return Map.of("exporter", exporterId.toString(), "name", name);
        });
    }
}
