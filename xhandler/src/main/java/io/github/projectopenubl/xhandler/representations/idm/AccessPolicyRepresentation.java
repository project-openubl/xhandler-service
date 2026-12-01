package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's AccessPolicySerializer: who may call one viewset's actions. */
@Schema(name = "AccessPolicy")
public record AccessPolicyRepresentation(
        @Schema(required = true) String xhHref,
        @Schema(required = true) String prn,
        @Schema(required = true) Instant xhCreated,
        Instant xhLastUpdated,
        @Schema(required = true, description = "El viewset (endpoint) que esta política autoriza.") String viewsetName,
        @Schema(required = true, description = "Sentencias allow/deny evaluadas en cada pedido (drf-access-policy).")
        List<Map<String, Object>> statements,
        @Schema(required = true, description = "Roles que se asignan al crear un objeto de este viewset.")
        List<Map<String, Object>> creationHooks,
        @Schema(description = "Cómo se limitan las listas a lo que el usuario puede ver; vacío lo apaga.")
        Map<String, Object> querysetScoping,
        @Schema(required = true, description = "Si un administrador la cambió respecto de su valor por defecto.") boolean customized) {}
