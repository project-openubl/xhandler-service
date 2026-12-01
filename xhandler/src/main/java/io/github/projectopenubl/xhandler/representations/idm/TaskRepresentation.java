package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's TaskSerializer, with this app's {@code xh_} prefix (DESIGN.md §10). */
@Schema(name = "Task")
public record TaskRepresentation(
        String xhHref,
        @Schema(description = "PRN de la tarea (`prn:xhandler.task:<uuid>`).") String prn,
        Instant xhCreated,
        Instant xhLastUpdated,
        @Schema(description = "waiting, skipped, running, completed, failed, canceled o canceling.") String state,
        String name,
        @Schema(description = "Identificador de correlación de los registros de la tarea.") String loggingCid,
        @Schema(description = "Href del usuario que despachó la tarea; null para tareas del sistema.") String createdBy,
        Instant unblockedAt,
        Instant startedAt,
        Instant finishedAt,
        TaskErrorRepresentation error,
        @Schema(description = "Siempre null, como en pulpcore.") String worker,
        String parentTask,
        List<String> childTasks,
        List<String> createdResources,
        List<String> createdResourcePrns,
        @Schema(description = "Recursos reservados; los compartidos llevan el prefijo `shared:`.") List<String> reservedResourcesRecord,
        Map<String, Object> result,
        @Schema(description = "Href del dominio de la tarea.") String xhDomain) {}
