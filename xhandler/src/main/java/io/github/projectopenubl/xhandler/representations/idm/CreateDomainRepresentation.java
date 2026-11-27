package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "CreateDomain")
public record CreateDomainRepresentation(
        @Schema(description = "Nombre del dominio en las rutas de la API: letras, números, guiones y guiones bajos; hasta 50 caracteres.",
                pattern = "^[-a-zA-Z0-9_]+$", maxLength = 50)
        @NotBlank String name,
        @Size(max = 200) String description) {}
