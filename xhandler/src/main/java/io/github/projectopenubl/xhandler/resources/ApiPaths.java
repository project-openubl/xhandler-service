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

    /**
     * {@code {root}{domain}/api/v1/}: where a domain's endpoints live; with domains disabled every
     * endpoint is under {@code {root}api/v1/} (pulp's find_api_root).
     */
    public static String domainApi(String domain) {
        return domainsEnabled() ? root() + domain + "/api/v1/" : api();
    }

    private static boolean domainsEnabled() {
        return ConfigProvider.getConfig().getOptionalValue("xhandler.domains.enabled", Boolean.class).orElse(false);
    }

    /** {@code {root}api/v1/}: endpoints without a domain (status, public), and every endpoint when domains are disabled. */
    public static String api() {
        return root() + "api/v1/";
    }

    /** A domain's own href, by pk under the default domain, as pulpcore renders it. */
    public static String domainHref(java.util.UUID id) {
        return domainApi(DomainsConfig.DEFAULT) + "domains/" + id + "/";
    }

    /** A task's href, under its own domain as pulpcore renders an object's href. */
    public static String taskHref(String domain, java.util.UUID id) {
        return domainApi(domain) + "tasks/" + id + "/";
    }

    /** A user's href (users are global: under the default domain). */
    public static String userHref(java.util.UUID id) {
        return domainApi(DomainsConfig.DEFAULT) + "users/" + id + "/";
    }

    /** A group's href (groups are global: under the default domain). */
    public static String groupHref(java.util.UUID id) {
        return domainApi(DomainsConfig.DEFAULT) + "groups/" + id + "/";
    }

    /** A role's href (roles are global: under the default domain). */
    public static String roleHref(java.util.UUID id) {
        return domainApi(DomainsConfig.DEFAULT) + "roles/" + id + "/";
    }

    /** A company's href, under its domain. */
    public static String companyHref(String domain, java.util.UUID id) {
        return domainApi(domain) + "companies/" + id + "/";
    }

    /** A report's href, under its company. */
    public static String reportHref(String domain, java.util.UUID companyId, java.util.UUID id) {
        return companyHref(domain, companyId) + "reports/" + id + "/";
    }

    /** Endpoints anyone can call: status and the public ones (keep in step with the auth paths in the config). */
    public static boolean isPublic(String path) {
        return !path.startsWith(root()) || path.equals(api() + "status") || path.startsWith(api() + "public/")
                // pulp's status inside each domain
                || path.matches(java.util.regex.Pattern.quote(root()) + "[^/]+/api/v1/status/?");
    }
}
