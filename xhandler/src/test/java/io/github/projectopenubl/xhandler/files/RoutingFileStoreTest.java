package io.github.projectopenubl.xhandler.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RoutingFileStoreTest {

    @Test
    void a_key_names_its_domain() {
        UUID domain = UUID.randomUUID();
        assertEquals(domain, RoutingFileStore.domainOf(FileStore.keyOf(domain, "abc")));
        assertEquals(domain, RoutingFileStore.domainOf(FileStore.keyOf(domain, "")));
        assertNull(RoutingFileStore.domainOf("platform/pse/cert"));
        assertNull(RoutingFileStore.domainOf("domain/not-a-uuid/x"));
    }

    @Test
    void a_presigned_link_carries_the_name_type_and_signature() {
        S3FileStore store = new S3FileStore(new S3Settings("https://s3.example.pe", "bucket", "us-east-1", Optional.of("AK"), Optional.of("SK"),
                Duration.ofSeconds(5), Duration.ofMinutes(5)), HttpClient.newHttpClient());
        String url = store.presign("domain/x/abc", Duration.ofMinutes(5), "F001-1.xml", "application/xml").toString();
        assertTrue(url.startsWith("https://s3.example.pe/bucket/domain/x/abc?"), url);
        assertTrue(url.contains("X-Amz-Signature=") && url.contains("X-Amz-Expires=300") && url.contains("X-Amz-Credential=AK"), url);
        assertTrue(url.contains("response-content-disposition=attachment") && url.contains("F001-1.xml"), url);
        assertTrue(url.contains("response-content-type=application%2Fxml"), url);
    }

    @Test
    void the_settings_never_print_the_keys() {
        S3Settings settings = new S3Settings("https://s3.example.pe", "bucket", "us-east-1", Optional.of("AK"), Optional.of("TOPSECRET"),
                Duration.ofSeconds(5), Duration.ofMinutes(5));
        assertTrue(!settings.toString().contains("TOPSECRET") && !settings.toString().contains("AK"), settings.toString());
    }
}
