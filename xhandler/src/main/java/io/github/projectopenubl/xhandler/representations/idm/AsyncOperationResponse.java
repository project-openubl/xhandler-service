package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's OperationPostponedResponse: a 202 naming the task that does the work. */
@Schema(name = "AsyncOperationResponse")
public record AsyncOperationResponse(@Schema(description = "Href de la tarea despachada.") String task) {}
