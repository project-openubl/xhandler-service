package io.github.projectopenubl.xhandler.files;

import java.util.HexFormat;
import java.util.UUID;

/**
 * Immutable, content-addressed file storage (DESIGN.md §13): files live under {@code
 * domain/{domainId}/{sha256}} and are never modified. Storing the same bytes twice is free, and an
 * orphan left by a rolled-back transaction is harmless. Implementations are thread-safe.
 */
public interface FileStore {

    record Stored(String key, String sha256, long size) {}

    Stored put(UUID domainId, byte[] content);

    byte[] get(String key);

    /** Deletions of domains and companies (§13). */
    void delete(String key);

    /** Every key under a prefix (a domain's {@code domain/{id}/}): deletions and migrations find even unreferenced files. */
    java.util.List<String> list(String prefix);

    /**
     * When {@code key} was stored, or empty when unknown: the orphan cleanup keeps files younger than
     * its protection time and those it can't date.
     */
    default java.util.Optional<java.time.Instant> lastModified(String key) {
        return java.util.Optional.empty();
    }

    /** Whether the store answers (for /api/v1/status). */
    boolean healthy();

    /**
     * A short-lived link to download {@code key} straight from object storage (pulpcore's
     * redirect_to_object_storage), or empty to stream it through the app.
     */
    default java.util.Optional<java.net.URI> downloadUrl(String key, String fileName, String contentType) {
        return java.util.Optional.empty();
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String keyOf(UUID domainId, String sha256) {
        return "domain/" + domainId + "/" + sha256;
    }
}
