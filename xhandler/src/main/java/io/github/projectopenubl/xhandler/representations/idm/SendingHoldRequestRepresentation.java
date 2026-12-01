package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Pauses the sending of the whole domain (no company) or of one company (its href or PRN). */
@Schema(name = "SendingHoldRequest")
public record SendingHoldRequestRepresentation(
        @Schema(description = "Href o PRN de la empresa; omítalo para pausar todo el dominio.", nullable = true) String company) {}
