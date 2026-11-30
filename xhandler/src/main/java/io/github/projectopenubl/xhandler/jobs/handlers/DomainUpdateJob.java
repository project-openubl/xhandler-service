package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Applies a domain update (PUT/PATCH /domains/{domain}), asynchronously as pulpcore's
 * AsyncUpdateMixin: the request validated it and reserved {@code domain:<id>}; the job sets what
 * the request carried ({@code name}, {@code description}, {@code labels}). A name taken in between
 * fails the job on the unique constraint.
 */
@ApplicationScoped
public class DomainUpdateJob implements JobHandler {
    public static final String NAME = "domains.update";

    private final DomainAccess access;
    private final DomainProvider domainProvider;
    private final AuditManager auditor;

    public DomainUpdateJob(DomainAccess access, DomainProvider domainProvider, AuditManager auditor) {
        this.access = access;
        this.domainProvider = domainProvider;
        this.auditor = auditor;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        UUID domainId = context.domainId();
        JsonNode args = context.args();
        return QuarkusTransaction.requiringNew().call(() -> {
            DomainScope scope = access.enterAsPlatform(domainId);
            DomainModel domain = domainProvider.getDomainForUpdate(domainId)
                    .orElseThrow(() -> new IllegalStateException("domain " + domainId + " is gone"));
            Map<String, Object> changes = new LinkedHashMap<>();
            if (args.has("name") && !args.get("name").asString().equals(domain.getName())) {
                changes.put("from", domain.getName());
                changes.put("to", args.get("name").asString());
                domain.setName(args.get("name").asString());
            }
            if (args.has("description")) {
                String description = args.get("description").isNull() ? null : args.get("description").asString();
                if (!Objects.equals(description, domain.getDescription())) {
                    domain.setDescription(description);
                    changes.put("description", true);
                }
            }
            if (args.has("labels")) {
                Map<String, String> labels = new LinkedHashMap<>();
                args.get("labels").properties().forEach(e -> labels.put(e.getKey(), e.getValue().isNull() ? null : e.getValue().asString()));
                if (!labels.equals(domain.getLabels())) {
                    domain.setLabels(labels);
                    changes.put("labels", true);
                }
            }
            domainProvider.flush();
            if (!changes.isEmpty()) {
                auditor.record(scope, changes.containsKey("to") ? "domain.renamed" : "domain.updated", "domain", domainId, changes);
            }
            return Map.<String, Object>of("name", domain.getName());
        });
    }
}
