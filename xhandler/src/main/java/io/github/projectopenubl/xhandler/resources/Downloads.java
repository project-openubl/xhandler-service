package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.files.FileStore;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.Optional;

/**
 * A stored file as a download: a {@code 302} to a short-lived link on the domain's own bucket when
 * it has one and redirect_to_object_storage is on (pulpcore's content app), else the bytes
 * through the API, as an attachment that is never rendered from the API's origin.
 */
final class Downloads {

    private Downloads() {}

    static Response of(FileStore files, String key, String contentType, String fileName) {
        Optional<URI> link = files.downloadUrl(key, fileName, contentType);
        if (link.isPresent()) {
            return Response.status(Response.Status.FOUND).location(link.get()).header("Cache-Control", "no-store").build();
        }
        return Response.ok(files.get(key)).type(contentType)
                .header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
                .header("X-Content-Type-Options", "nosniff").build();
    }
}
