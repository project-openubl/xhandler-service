package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Creates an exporter, or renames one (PUT/PATCH). */
@Schema(name = "DomainExporterRequest")
public record ExporterRequestRepresentation(@Schema(required = true, description = "Nombre único del exportador en el dominio.") String name) {}
