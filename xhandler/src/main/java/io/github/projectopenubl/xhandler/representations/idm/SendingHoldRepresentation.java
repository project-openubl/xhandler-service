package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A pause of the sending to SUNAT: of the whole domain ({@code company} null) or of one company. */
@Schema(name = "SendingHold")
public record SendingHoldRepresentation(
        String xhHref,
        @Schema(description = "PRN de la pausa (`prn:xhandler.sendinghold:<uuid>`).") String prn,
        Instant xhCreated,
        Instant xhLastUpdated,
        @Schema(description = "La empresa pausada (href), o null si se pausa todo el dominio.") String company,
        @Schema(description = "Quién pausó el envío.") String createdBy) {}
