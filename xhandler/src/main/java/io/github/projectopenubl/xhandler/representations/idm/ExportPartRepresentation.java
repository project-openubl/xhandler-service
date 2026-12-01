package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A file of an export (its name is the key in {@code output_file_info}); its storage key stays internal. */
@Schema(name = "ExportFileInfo")
public record ExportPartRepresentation(
        @Schema(required = true, description = "Tamaño en bytes.") long size,
        @Schema(description = "Comprobantes (o recepciones) en el archivo; en el índice, todos los comprobantes.") Integer documents) {}
