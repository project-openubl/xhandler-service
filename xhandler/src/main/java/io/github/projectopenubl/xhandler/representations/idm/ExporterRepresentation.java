package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** An exporter of the domain's data, as pulpcore's Exporter: a name and its last finished export. */
@Schema(name = "DomainExporter")
public record ExporterRepresentation(
        String xhHref,
        @Schema(description = "PRN del exportador (`prn:xhandler.exporter:<uuid>`).") String prn,
        Instant xhCreated,
        Instant xhLastUpdated,
        @Schema(required = true, description = "Nombre único del exportador en el dominio.") String name,
        @Schema(description = "La última exportación terminada (href).", nullable = true) String lastExport) {}
