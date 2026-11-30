package io.github.projectopenubl.xhandler.security;

import java.util.UUID;

/**
 * Who is calling: a person ({@code kind=user}, subject = token {@code sub}) or a machine client
 * ({@code kind=client}, subject = token {@code azp}, the client id). {@code userId} is the caller's
 * row in {@code app_user} (DESIGN.md §6), null for platform work and the admin API.
 */
public record Actor(String kind, String subject, boolean emailVerified, UUID userId) {

    /** Platform work (workers, schedules, the admin API's jobs). */
    public static final Actor PLATFORM = new Actor("platform", "worker", false, null);

    public boolean isUser() {
        return "user".equals(kind);
    }

    /** Audit log identity, e.g. {@code user:4f3c…} or {@code client:acme-erp}. */
    public String auditName() {
        return kind + ":" + subject;
    }
}
