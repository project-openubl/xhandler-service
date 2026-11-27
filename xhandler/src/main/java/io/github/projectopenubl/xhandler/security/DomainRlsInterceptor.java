package io.github.projectopenubl.xhandler.security;

import io.agroal.api.AgroalPoolInterceptor;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.interceptor.Interceptor;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.jboss.logging.Logger;

/**
 * Runs every pooled connection as the non-owner role {@code xhandler_app}, so PostgreSQL row-level
 * security applies (DESIGN.md §6). Until a transaction sets {@code app.domain_id} (see {@link
 * DomainAccess}), queries see no rows: forgetting the domain fails closed.
 *
 * <p>Flyway migrates at startup, before {@link StartupEvent}, as the connecting (owner) user.
 */
@ApplicationScoped
public class DomainRlsInterceptor implements AgroalPoolInterceptor {

    private static final Logger LOG = Logger.getLogger(DomainRlsInterceptor.class);

    private static volatile boolean ready;

    // Before any other startup observer, so no bean gets an owner connection after startup
    void onStart(@Observes @Priority(Interceptor.Priority.PLATFORM_BEFORE) StartupEvent event) {
        ready = true;
    }

    @Override
    public void onConnectionAcquire(Connection connection) {
        if (!ready) {
            return;
        }
        execute(connection, "SET ROLE xhandler_app");
    }

    @Override
    public void onConnectionReturn(Connection connection) {
        if (!ready) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("RESET app.domain_id; RESET ROLE");
        } catch (SQLException e) {
            // A broken connection: the pool discards it
            LOG.debugf(e, "could not reset a returned connection");
        }
    }

    private static void execute(Connection connection, String sql) {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("could not set the database role", e);
        }
    }
}
