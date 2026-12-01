package io.github.projectopenubl.xhandler.files;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A minimal Azure Blob Storage client (pulpcore's AzureStorage backend): block blobs in one
 * container, PUT, GET, HEAD, DELETE and list with Shared Key authorization, plus service SAS links
 * for redirect_to_object_storage. Enough for immutable, content-addressed objects. Thread-safe.
 */
public class AzureFileStore implements FileStore, DirectDownloads {

    private static final String VERSION = "2021-08-06";
    private static final DateTimeFormatter RFC1123 = DateTimeFormatter.RFC_1123_DATE_TIME;
    private static final DateTimeFormatter SAS_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");
    private static final Pattern NAME = Pattern.compile("<Name>([^<]+)</Name>");
    private static final Pattern NEXT_MARKER = Pattern.compile("<NextMarker>([^<]*)</NextMarker>");

    /** Where the blobs live; {@code endpoint} is the account's blob endpoint without a trailing slash. */
    public record Settings(String endpoint, String accountName, String accountKey, String container, Duration downloadTtl, Duration timeout) {
        @Override
        public String toString() {
            return "AzureSettings[endpoint=" + endpoint + ", container=" + container + "]";
        }
    }

    private final Settings settings;
    private final HttpClient http;
    private final byte[] key;

    public AzureFileStore(Settings settings, HttpClient http) {
        this.settings = settings;
        this.http = http;
        this.key = Base64.getDecoder().decode(settings.accountKey());
    }

    /** The blob endpoint for an account: a connection string's BlobEndpoint, else {@code {protocol}://{account}.blob.{suffix}}. */
    public static String endpoint(String accountName, boolean ssl, String endpointSuffix, String connectionString) {
        if (connectionString != null && !connectionString.isBlank()) {
            for (String part : connectionString.split(";")) {
                int eq = part.indexOf('=');
                if (eq > 0 && part.substring(0, eq).strip().equalsIgnoreCase("BlobEndpoint")) {
                    return strip(part.substring(eq + 1).strip());
                }
            }
        }
        return (ssl ? "https" : "http") + "://" + accountName + ".blob." + endpointSuffix;
    }

    private static String strip(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** Proves the container answers to these settings (pulpcore's _validate_storage_backend). */
    public void check() {
        HttpResponse<byte[]> response = send("GET", "", null, Map.of("restype", "container"), Map.of());
        if (response.statusCode() != 200) {
            throw new S3FileStore.StorageException("Azure container check failed with HTTP " + response.statusCode());
        }
    }

    /** Creates the container (tests and first use of an empty account). */
    public void createContainer() {
        HttpResponse<byte[]> response = send("PUT", "", new byte[0], Map.of("restype", "container"), Map.of());
        if (response.statusCode() != 201 && response.statusCode() != 409) {
            throw new S3FileStore.StorageException("Azure container creation failed with HTTP " + response.statusCode());
        }
    }

    @Override
    public Stored put(UUID domainId, byte[] content) {
        String sha256 = FileStore.sha256(content);
        String blob = FileStore.keyOf(domainId, sha256);
        if (send("HEAD", blob, null, Map.of(), Map.of()).statusCode() != 200) {
            HttpResponse<byte[]> response = send("PUT", blob, content, Map.of(), Map.of("x-ms-blob-type", "BlockBlob"));
            if (response.statusCode() / 100 != 2) {
                throw new S3FileStore.StorageException("Azure PUT failed with HTTP " + response.statusCode());
            }
        }
        return new Stored(blob, sha256, content.length);
    }

    @Override
    public java.util.Optional<java.time.Instant> lastModified(String key) {
        HttpResponse<byte[]> response = send("HEAD", key, null, Map.of(), Map.of());
        if (response.statusCode() != 200) {
            return java.util.Optional.empty();
        }
        return response.headers().firstValue("Last-Modified").map(v -> {
            try {
                return java.time.ZonedDateTime.parse(v, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            } catch (java.time.format.DateTimeParseException e) {
                return null;
            }
        });
    }

    @Override
    public byte[] get(String blob) {
        HttpResponse<byte[]> response = send("GET", blob, null, Map.of(), Map.of());
        if (response.statusCode() != 200) {
            throw new S3FileStore.StorageException("Azure GET failed with HTTP " + response.statusCode());
        }
        return response.body();
    }

    @Override
    public void delete(String blob) {
        HttpResponse<byte[]> response = send("DELETE", blob, null, Map.of(), Map.of());
        if (response.statusCode() / 100 != 2 && response.statusCode() != 404) {
            throw new S3FileStore.StorageException("Azure DELETE failed with HTTP " + response.statusCode());
        }
    }

    @Override
    public List<String> list(String prefix) {
        List<String> names = new ArrayList<>();
        String marker = null;
        do {
            Map<String, String> query = new TreeMap<>(Map.of("restype", "container", "comp", "list", "prefix", prefix));
            if (marker != null) {
                query.put("marker", marker);
            }
            HttpResponse<byte[]> response = send("GET", "", null, query, Map.of());
            if (response.statusCode() != 200) {
                throw new S3FileStore.StorageException("Azure list failed with HTTP " + response.statusCode());
            }
            String xml = new String(response.body(), StandardCharsets.UTF_8);
            Matcher m = NAME.matcher(xml);
            while (m.find()) {
                names.add(m.group(1).replace("&amp;", "&"));
            }
            Matcher next = NEXT_MARKER.matcher(xml);
            marker = next.find() && !next.group(1).isEmpty() ? next.group(1) : null;
        } while (marker != null);
        return names;
    }

    @Override
    public boolean healthy() {
        try {
            check();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public Optional<Duration> downloadTtl() {
        return Optional.of(settings.downloadTtl());
    }

    /** A read-only service SAS link to one blob, with the response's file name and type. */
    @Override
    public URI presign(String blob, Duration ttl, String fileName, String contentType) {
        String expiry = SAS_TIME.format(ZonedDateTime.now(ZoneOffset.UTC).plus(ttl));
        String disposition = fileName == null ? "" : "attachment; filename=\"" + fileName + "\"";
        String type = contentType == null ? "" : contentType;
        String canonical = "/blob/" + settings.accountName() + "/" + settings.container() + "/" + blob;
        String toSign = String.join("\n", "r", "", expiry, canonical, "", "", "", VERSION, "b", "", "", "", disposition, "", "", type);
        String signature = Base64.getEncoder().encodeToString(hmac(toSign));
        StringBuilder query = new StringBuilder("sv=").append(VERSION).append("&sr=b&sp=r&se=").append(encode(expiry));
        if (!disposition.isEmpty()) {
            query.append("&rscd=").append(encode(disposition));
        }
        if (!type.isEmpty()) {
            query.append("&rsct=").append(encode(type));
        }
        query.append("&sig=").append(encode(signature));
        return URI.create(settings.endpoint() + "/" + settings.container() + "/" + blob + "?" + query);
    }

    private HttpResponse<byte[]> send(String method, String blob, byte[] body, Map<String, String> query, Map<String, String> extraHeaders) {
        String path = "/" + settings.container() + (blob.isEmpty() ? "" : "/" + blob);
        URI endpoint = URI.create(settings.endpoint());
        String fullPath = (endpoint.getRawPath() == null ? "" : endpoint.getRawPath()) + path;
        StringBuilder queryString = new StringBuilder();
        for (var e : new TreeMap<>(query).entrySet()) {
            queryString.append(queryString.isEmpty() ? "" : "&").append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        String date = RFC1123.format(ZonedDateTime.now(ZoneOffset.UTC));
        TreeMap<String, String> msHeaders = new TreeMap<>();
        msHeaders.put("x-ms-date", date);
        msHeaders.put("x-ms-version", VERSION);
        msHeaders.putAll(extraHeaders);
        long length = body == null ? 0 : body.length;
        StringBuilder canonicalHeaders = new StringBuilder();
        msHeaders.forEach((k, v) -> canonicalHeaders.append(k).append(':').append(v).append('\n'));
        StringBuilder canonicalResource = new StringBuilder("/").append(settings.accountName()).append(fullPath);
        for (var e : new TreeMap<>(query).entrySet()) {
            canonicalResource.append('\n').append(e.getKey().toLowerCase(java.util.Locale.ROOT)).append(':').append(e.getValue());
        }
        // Shared Key (2015-02-21 and later): an empty Content-Length when there is no body
        String toSign = method + "\n\n\n" + (length > 0 ? String.valueOf(length) : "")
                + "\n\n" + ("PUT".equals(method) && body != null ? "application/octet-stream" : "") + "\n\n\n\n\n\n\n"
                + canonicalHeaders + canonicalResource;
        HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create(settings.endpoint() + path + (queryString.isEmpty() ? "" : "?" + queryString)))
                .timeout(settings.timeout())
                .header("Authorization", "SharedKey " + settings.accountName() + ":" + Base64.getEncoder().encodeToString(hmac(toSign)));
        msHeaders.forEach(request::header);
        if ("PUT".equals(method) && body != null) {
            request.header("Content-Type", "application/octet-stream");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (java.io.IOException e) {
            throw new S3FileStore.StorageException("Azure " + method + " failed: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new S3FileStore.StorageException("Azure " + method + " interrupted");
        }
    }

    private byte[] hmac(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
