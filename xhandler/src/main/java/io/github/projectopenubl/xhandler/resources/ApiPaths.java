package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.security.DomainsConfig;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * The API's URL shape, as pulpcore's ({@code find_url.py}): every endpoint under the API root
 * ({@code xhandler.api-root}, pulp's {@code API_ROOT}); a domain's endpoints under
 * {@code {root}{domain}/api/v1/}, and with domains disabled under {@code {root}api/v1/} too.
 */
public final class ApiPaths {

    private ApiPaths() {}

    /** The API root with its trailing slash, e.g. {@code /xhandler/}. */
    public static String root() {
        String root = ConfigProvider.getConfig().getOptionalValue("xhandler.api-root", String.class).orElse("/xhandler");
        return root.endsWith("/") ? root : root + "/";
    }

    /** {@code {root}{domain}/api/v1/}: where a domain's endpoints live. */
    public static String domainApi(String domain) {
        return root() + domain + "/api/v1/";
    }

    /** {@code {root}api/v1/}: endpoints without a domain (status, public), and every endpoint when domains are disabled. */
    public static String api() {
        return root() + "api/v1/";
    }

    /** A domain's own href, under the default domain as pulpcore renders it. */
    public static String domainHref(String name) {
        return domainApi(DomainsConfig.DEFAULT) + "domains/" + name + "/";
    }

    /** Endpoints anyone can call: status and the public ones (keep in step with the auth paths in the config). */
    public static boolean isPublic(String path) {
        return !path.startsWith(root()) || path.equals(api() + "status") || path.startsWith(api() + "public/");
    }

    /** The platform console (its own API under the root). */
    public static boolean isAdmin(String path) {
        return path.startsWith(root() + "api/admin/");
    }
}
