package io.github.projectopenubl.xhandler.files;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/** An object store that can hand out short-lived download links (pulpcore's redirect_to_object_storage). */
public interface DirectDownloads {

    /** How long a link works (S3's querystring_expire, Azure's expiration_secs); empty: no links. */
    Optional<Duration> downloadTtl();

    URI presign(String key, Duration ttl, String fileName, String contentType);
}
