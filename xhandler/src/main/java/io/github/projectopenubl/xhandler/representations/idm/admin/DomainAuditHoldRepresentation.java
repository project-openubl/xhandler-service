package io.github.projectopenubl.xhandler.representations.idm.admin;

import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A domain's tax-audit hold. */
@Schema(name = "DomainAuditHold")
public record DomainAuditHoldRepresentation(UUID domainId, boolean auditHold) {}
