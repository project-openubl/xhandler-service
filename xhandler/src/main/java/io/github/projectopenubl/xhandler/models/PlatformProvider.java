package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Platform administration queries (DESIGN.md §15, §24.1): cross-domain lookups and platform-wide
 * tables. Every method joins the caller's transaction.
 */
public interface PlatformProvider {

    record EndpointRow(String id, String breakerState, Instant breakerUntil, int concurrencyCap, boolean paused) {}

    record MigrationRow(String version, String description, boolean success, LocalDateTime installedOn) {}

    List<EndpointRow> getEndpoints();

    EndpointRow getEndpoint(String id);

    /** Returns the number of updated rows (0: unknown endpoint). */
    int setEndpointPaused(String id, boolean paused);

    /** Returns the number of updated rows (0: unknown endpoint). */
    int setEndpointConcurrencyCap(String id, int concurrencyCap);

    List<MigrationRow> getMigrations();


    /** Makes due again the stuck non-definitive documents; returns how many. */
    int requeueStuckDocuments();

}
