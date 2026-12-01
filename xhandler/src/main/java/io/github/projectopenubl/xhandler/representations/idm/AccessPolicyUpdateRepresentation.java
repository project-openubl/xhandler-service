package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's AccessPolicy update: the statements (required on PUT), creation hooks and queryset scoping. */
@Schema(name = "AccessPolicyUpdate")
public record AccessPolicyUpdateRepresentation(
        List<Map<String, Object>> statements,
        List<Map<String, Object>> creationHooks,
        Map<String, Object> querysetScoping) {}
