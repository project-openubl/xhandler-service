package io.github.projectopenubl.xhandler.representations.idm.admin;

import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A domain's status after a lifecycle change. */
@Schema(name = "DomainStatus")
public record DomainStatusRepresentation(UUID domainId, String status) {}
