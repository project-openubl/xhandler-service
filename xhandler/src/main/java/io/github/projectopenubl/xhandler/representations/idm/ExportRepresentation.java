package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An export of the domain, as pulpcore's Export: the task that builds it, what it exported and,
 * once done, its files ({@code output_file_info}, the index first), each downloaded by name.
 */
@Schema(name = "DomainExport")
public record ExportRepresentation(
        String xhHref,
        @Schema(description = "PRN de la exportación (`prn:xhandler.domainexport:<uuid>`).") String prn,
        Instant xhCreated,
        @Schema(description = "La tarea que genera la exportación (href).", nullable = true) String task,
        @Schema(description = "Lo exportado: el dominio (href).") List<String> exportedResources,
        @Schema(description = "Parámetros de la exportación.") Map<String, Object> params,
        @Schema(description = "Archivos de la exportación por nombre (vacío hasta que termine).") Map<String, ExportPartRepresentation> outputFileInfo) {}
