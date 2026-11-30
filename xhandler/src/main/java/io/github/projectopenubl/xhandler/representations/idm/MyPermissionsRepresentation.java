package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "MyPermissions")
public record MyPermissionsRepresentation(@Schema(required = true) List<String> permissions) {}
