package io.github.projectopenubl.xhandler.utils;

import java.util.UUID;

/**
 * pulpcore's Pulp Resource Names ({@code util.get_prn}): {@code prn:xhandler.<model>:<uuid>}. Tasks
 * reserve model resources by PRN, and every representation carries its own.
 */
public final class Prn {

    private Prn() {}

    public static String of(String model, UUID id) {
        return "prn:xhandler." + model + ":" + id;
    }

    public static String domain(UUID id) {
        return of("domain", id);
    }

    public static String company(UUID id) {
        return of("company", id);
    }

    public static String user(UUID id) {
        return of("user", id);
    }

    public static String group(UUID id) {
        return of("group", id);
    }

    public static String role(UUID id) {
        return of("role", id);
    }

    public static String task(UUID id) {
        return of("task", id);
    }

    /** A shared reservation of {@code resource}, as pulp records it ({@code shared:<resource>}). */
    public static String shared(String resource) {
        return "shared:" + resource;
    }
}
