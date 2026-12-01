package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A failed task's error, as pulpcore's: {@code error_code} only for known failures ({@code XHnnnn}). */
@Schema(name = "TaskError")
public record TaskErrorRepresentation(String description, String traceback, String errorCode) {}
