package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * pulpcore's TaskFilter over the open domain's tasks: every list is "any of" (empty = no filter),
 * datetime bounds are {@code column op value}, and {@code ordering} is a list of columns with an
 * optional {@code -} prefix (newest first by default, with a stable tiebreak).
 */
public record TaskFilter(
        List<UUID> ids,
        List<String> states,
        List<String> stateNot,
        List<String> names,
        String nameContains,
        List<String> nameNot,
        String loggingCid,
        String loggingCidContains,
        List<Bound> bounds,
        List<String> reservedAny,
        List<String> exclusiveAny,
        List<String> sharedAny,
        String createdResource,
        List<String> ordering,
        UUID parentTask,
        UUID childTask,
        io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery q) {

    /** {@code column} is one of created_at, started_at, finished_at, unblocked_at; {@code op} one of {@code < <= > >=}. */
    public record Bound(String column, String op, Instant value) {}
}
