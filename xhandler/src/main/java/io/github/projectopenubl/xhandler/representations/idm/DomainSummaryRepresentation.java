package io.github.projectopenubl.xhandler.representations.idm;

import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "DomainSummary")
public record DomainSummaryRepresentation(UUID id, String name, String description, String role) {}
