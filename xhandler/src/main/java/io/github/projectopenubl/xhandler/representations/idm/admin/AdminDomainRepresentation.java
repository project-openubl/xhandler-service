package io.github.projectopenubl.xhandler.representations.idm.admin;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A domain as the platform sees it: account metadata, never its documents. */
@Schema(name = "AdminDomain")
public record AdminDomainRepresentation(UUID id, String name, String description, String status, String createdBy, Instant createdAt, boolean sendingPaused, boolean auditHold, boolean archivePlan, Instant deleteAfter, long companies) {}
