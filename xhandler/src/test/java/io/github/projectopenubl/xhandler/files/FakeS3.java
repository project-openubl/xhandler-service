package io.github.projectopenubl.xhandler.files;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A path-style S3 in the test JVM ({@code /bucket/key}): PUT, GET, HEAD, DELETE and
 * ListObjectsV2, enough for {@link S3FileStore}. Only the buckets it was created with exist, and
 * signed requests must carry an Authorization header (the signature itself isn't checked).
 */
public class FakeS3 implements AutoCloseable {

    private final HttpServer server;
    private final Set<String> buckets;
    private final Map<String, Map<String, byte[]>> objects = new ConcurrentHashMap<>();

    public FakeS3(String... buckets) throws IOException {
        this.buckets = Set.of(buckets);
        for (String bucket : buckets) {
            objects.put(bucket, new ConcurrentHashMap<>());
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public String endpoint() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The keys a bucket holds under a prefix. */
    public Set<String> keys(String bucket, String prefix) {
        return new TreeMap<>(objects.get(bucket)).keySet().stream().filter(k -> k.startsWith(prefix))
                .collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getRawPath().substring(1);
        int slash = path.indexOf('/');
        String bucket = slash < 0 ? path : path.substring(0, slash);
        String key = slash < 0 ? "" : URLDecoder.decode(path.substring(slash + 1), StandardCharsets.UTF_8);
        String method = exchange.getRequestMethod();
        if (!buckets.contains(bucket)) {
            send(exchange, 404, new byte[0]);
            return;
        }
        Map<String, byte[]> store = objects.get(bucket);
        if (key.isEmpty() && "GET".equals(method)) {
            String prefix = "";
            String query = exchange.getRequestURI().getRawQuery();
            for (String part : query == null ? new String[0] : query.split("&")) {
                if (part.startsWith("prefix=")) {
                    prefix = URLDecoder.decode(part.substring("prefix=".length()), StandardCharsets.UTF_8);
                }
            }
            StringBuilder xml = new StringBuilder("<ListBucketResult><IsTruncated>false</IsTruncated>");
            for (String k : keys(bucket, prefix)) {
                xml.append("<Contents><Key>").append(k).append("</Key></Contents>");
            }
            send(exchange, 200, xml.append("</ListBucketResult>").toString().getBytes(StandardCharsets.UTF_8));
            return;
        }
        switch (method) {
            case "HEAD" -> {
                if (key.isEmpty() || store.containsKey(key)) {
                    exchange.sendResponseHeaders(200, -1);
                } else {
                    exchange.sendResponseHeaders(404, -1);
                }
                exchange.close();
            }
            case "PUT" -> {
                store.put(key, exchange.getRequestBody().readAllBytes());
                send(exchange, 200, new byte[0]);
            }
            case "GET" -> {
                byte[] body = store.get(key);
                send(exchange, body == null ? 404 : 200, body == null ? new byte[0] : body);
            }
            case "DELETE" -> {
                store.remove(key);
                send(exchange, 204, new byte[0]);
            }
            default -> send(exchange, 405, new byte[0]);
        }
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
