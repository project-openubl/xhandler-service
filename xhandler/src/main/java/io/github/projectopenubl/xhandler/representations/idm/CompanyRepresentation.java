package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "CompanyView")
public record CompanyRepresentation(
        @Schema(required = true) String xhHref,
        @Schema(required = true) String prn,
        @Schema(required = true) Instant xhCreated,
        @Schema(required = true) Instant xhLastUpdated,
        UUID id, String ruc, String razonSocial, String nombreComercial, String sunatEnv,
        String emissionMode, Instant rucVerifiedAt, String email, boolean deliveredOnEmitDefault,
        String direccion, String pdfFormat, boolean emailOnAccept, boolean hasLogo,
        String libroReclamacionesUrl,
        @Schema(description = "false: desactivada, no emite comprobantes hasta reactivarla.") boolean active,
        @Schema(description = "Asunto del correo al comprador; null usa el predeterminado.") String emailSubject,
        @Schema(description = "Cuerpo del correo al comprador; null usa el predeterminado.") String emailBody) {}
