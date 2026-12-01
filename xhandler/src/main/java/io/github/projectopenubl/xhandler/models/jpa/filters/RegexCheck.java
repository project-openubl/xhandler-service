package io.github.projectopenubl.xhandler.models.jpa.filters;

import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.persistence.EntityManager;
import java.sql.SQLException;

/**
 * Whether PostgreSQL accepts a user's regular expression (the {@code __regex}/{@code __iregex}
 * lookups run as {@code ~}/{@code ~*}). The pattern is never compiled in Java: PostgreSQL parses
 * it in a transaction of its own, so a refused one doesn't spoil the request's transaction.
 */
final class RegexCheck {

    /** PostgreSQL's invalid_regular_expression. */
    private static final String INVALID_REGEX = "2201B";

    private RegexCheck() {}

    static boolean isValid(String pattern) {
        EntityManager em = Arc.container().instance(EntityManager.class).get();
        try {
            QuarkusTransaction.requiringNew().run(() -> em.createNativeQuery("SELECT '' ~ CAST(:p AS text)")
                    .setParameter("p", pattern)
                    .getSingleResult());
            return true;
        } catch (RuntimeException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof SQLException sql && INVALID_REGEX.equals(sql.getSQLState())) {
                    return false;
                }
            }
            throw e;
        }
    }
}
