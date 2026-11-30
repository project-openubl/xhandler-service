package io.github.projectopenubl.xhandler.representations.idm.admin;

import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A domain's archive plan. */
@Schema(name = "DomainArchivePlan")
public record DomainArchivePlanRepresentation(UUID domainId, boolean archivePlan) {}
