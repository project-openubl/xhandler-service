package io.github.projectopenubl.xhandler;

import static io.restassured.RestAssured.given;

import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.eclipse.microprofile.config.ConfigProvider;

/** Test helpers: real Keycloak tokens (Dev Services) and common API calls. */
public final class Api {

    private static final KeycloakTestClient KEYCLOAK = new KeycloakTestClient();

    private static final Map<UUID, String> NAMES = new ConcurrentHashMap<>();

    private Api() {}

    /** A person from the dev realm (password = username). */
    public static RequestSpecification as(String user) {
        return given().auth().oauth2(KEYCLOAK.getAccessToken(user)).contentType("application/json");
    }

    /** The acme-erp machine client (client credentials). */
    public static RequestSpecification asAcmeErp() {
        String authServer = ConfigProvider.getConfig().getValue("quarkus.oidc.auth-server-url", String.class);
        String token = given().formParams(Map.of(
                        "grant_type", "client_credentials", "client_id", "acme-erp", "client_secret", "acme-secret"))
                .post(authServer + "/protocol/openid-connect/token")
                .then()
                .statusCode(200)
                .extract()
                .path("access_token");
        return given().auth().oauth2(token).contentType("application/json");
    }

    /** The user's first domain, created on first use. */
    public static UUID domainOf(String user) {
        List<Map<String, Object>> domains = as(user).queryParam("ordering", "xh_created").get("/xhandler/default/api/v1/domains")
                .then().statusCode(200).extract().path("results");
        // The default domain is every installation's, not the user's own
        domains = domains.stream().filter(d -> !"default".equals(d.get("name"))).toList();
        domains.forEach(d -> NAMES.put(idOfHref((String) d.get("xh_href")), (String) d.get("name")));
        if (!domains.isEmpty()) {
            UUID first = idOfHref((String) domains.get(0).get("xh_href"));
            // A domain the user created with a plain POST holds only pulp's creation-hook role
            // (domain_owner on the Domain object): give the domain-level roles once per run
            if (WORKING.add(user + "@" + first)) {
                assignRoles(user, first, INSIDE_OWNER);
            }
            return first;
        }
        return createDomain(user, "Dominio de " + user);
    }

    /** A new domain with a random name, owned by {@code user}. */
    public static UUID createDomain(String user, String description) {
        canCreateDomains(user);
        String name = randomDomainName();
        String href = as(user).body(Map.of("name", name, "description", description, "storage_class", "xhandler.storage.FileSystem",
                        "storage_settings", Map.of("location", fileSystemLocation())))
                .post("/xhandler/default/api/v1/domains")
                .then().statusCode(201).extract().path("xh_href");
        UUID domainId = idOfHref(href);
        NAMES.put(domainId, name);
        // pulp's creation hook makes the creator domain_owner of the Domain object only; working inside
        // it takes domain-level roles, which an administrator gives (as before, an owner works there)
        assignRoles(user, domainId, INSIDE_OWNER);
        return domainId;
    }

    private static final java.util.Set<String> WORKING = ConcurrentHashMap.newKeySet();

    /** Where test domains keep their files (pulp's FileSystem backend): the tests' storage directory. */
    public static String fileSystemLocation() {
        return java.nio.file.Path.of("target/test-files").toAbsolutePath().toString();
    }

    /** The id an href ends with ({@code …/domains/<uuid>/}). */
    public static UUID idOfHref(String href) {
        String path = href.endsWith("/") ? href.substring(0, href.length() - 1) : href;
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /** A domain's href, by pk under the default domain (pulp's pulp_href). */
    public static String domainHref(UUID domainId) {
        return "/xhandler/default/api/v1/domains/" + domainId + "/";
    }

    /** What the old domain-wide roles became (pulp's per-model roles on the domain, V10__pulp_rbac.sql and V13). */
    public static final List<String> INSIDE_OWNER = List.of("company_creator", "company_owner", "document_owner", "draft_owner", "report_owner",
            "reception_owner", "sire_owner", "catalog_owner", "webhook_owner", "senderdomain_owner", "emailsuppression_owner",
            "notification_owner", "task_owner", "sendinghold_viewer");
    static final List<String> INSIDE_OPERATOR = List.of("document_owner", "draft_owner", "report_owner", "reception_owner", "sire_owner",
            "catalog_owner", "task_owner", "company_viewer", "webhook_viewer", "senderdomain_viewer", "emailsuppression_viewer",
            "notification_viewer", "sendinghold_viewer");
    static final List<String> INSIDE_VIEWER = List.of("company_viewer", "document_viewer", "draft_viewer", "report_viewer",
            "reception_viewer", "sire_viewer", "catalog_viewer", "webhook_viewer", "senderdomain_viewer", "emailsuppression_viewer",
            "notification_viewer", "task_viewer", "sendinghold_viewer");

    /** olga (a platform administrator, pulp's superuser) gives {@code roles} to {@code user} on the domain (domain-level). */
    public static void assignRoles(String user, UUID domainId, List<String> roles) {
        String id = userId(user);
        for (String role : roles) {
            assign(id, Map.of("role", "xhandler." + role, "domain", domainHref(domainId)));
        }
    }

    /** olga gives {@code role} to {@code user} on the Domain object itself (object-level). */
    public static void assignOnDomain(String user, UUID domainId, String role) {
        assign(userId(user), Map.of("role", role, "content_object", domainHref(domainId)));
    }

    private static void assign(String userId, Map<String, String> body) {
        int status = as("olga").body(body).post("/xhandler/default/api/v1/users/" + userId + "/roles").then().extract().statusCode();
        // 400: assigned by an earlier run (the database outlives runs)
        if (status != 201 && status != 400) {
            throw new IllegalStateException("couldn't assign " + body + ": " + status);
        }
    }

    private static final java.util.Set<String> CREATORS = ConcurrentHashMap.newKeySet();

    /**
     * Gives {@code user} pulpcore's domain creator role (global {@code xhandler.domain_creator}),
     * through olga, a platform administrator; an assignment from an earlier run is fine.
     */
    public static void canCreateDomains(String user) {
        if (CREATORS.contains(user)) {
            return;
        }
        int status = as("olga").body(Map.of("role", "xhandler.domain_creator")).post("/xhandler/default/api/v1/users/" + userId(user) + "/roles")
                .then().extract().statusCode();
        if (status != 201 && status != 400) {
            throw new IllegalStateException("couldn't make " + user + " a domain creator: " + status);
        }
        CREATORS.add(user);
    }

    /**
     * Waits until a task ends and answers its final state: {@code task} is the href a 202 answers
     * (pulpcore's {@code {"task": href}}), read by {@code user}.
     */
    /** The id of what a task created (the last segment of its first created resource's href), once the task records it. */
    public static String createdResourceId(String user, String task) {
        String href = as(user).get(task).then().statusCode(200).extract().path("created_resources[0]");
        String[] segments = href.split("/");
        return segments[segments.length - 1];
    }

    public static String awaitTask(String user, String task) {
        String[] state = {null};
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(30)).until(() -> {
            Response r = as(user).get(task);
            if (r.statusCode() == 200) {
                String s = r.path("state");
                if (List.of("skipped", "completed", "failed", "canceled").contains(s)) {
                    state[0] = s;
                    return true;
                }
            }
            return false;
        });
        return state[0];
    }

    /** A valid domain name no other run uses (the database outlives test runs). */
    public static String randomDomainName() {
        return "d-" + UUID.randomUUID();
    }

    /**
     * The name (path segment) of a domain created or listed through these helpers. API paths name
     * domains; the tests keep ids, which the database and row-level security use.
     */
    public static String nameOf(UUID domainId) {
        String name = NAMES.get(domainId);
        if (name == null) {
            throw new IllegalStateException("unknown domain " + domainId + ": create it through Api");
        }
        return name;
    }

    /** Records the name of a domain a test created or renamed itself. */
    public static void named(UUID domainId, String name) {
        NAMES.put(domainId, name);
    }

    /** A random RUC that won't collide between tests (RUCs are unique on the platform). */
    public static String randomRuc() {
        return "20" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }

    public static UUID createCompany(String user, UUID domainId, String ruc) {
        Response response = as(user).body(Map.of("ruc", ruc, "razon_social", "Empresa " + ruc))
                .post("/xhandler/" + nameOf(domainId) + "/api/v1/companies");
        response.then().statusCode(201);
        return UUID.fromString(response.path("id"));
    }

    /** Mirrors the user into xhandler (any authenticated call does) and returns their user id. */
    public static String userId(String user) {
        return as(user).get("/xhandler/default/api/v1/me").then().statusCode(200).extract().path("id");
    }

    /**
     * Gives {@code user} what one of the old domain roles meant ({@code xhandler.domain_owner},
     * {@code _admin}, {@code _operator}, {@code _viewer}), as V10__pulp_rbac.sql maps them: a role on
     * the Domain object plus per-model roles on the domain; any other role is assigned on the domain.
     * olga assigns (pulp's role assignments are superuser-only); {@code owner} is kept for the callers.
     */
    public static void grant(String owner, UUID domainId, String role, String user) {
        switch (role) {
            case "xhandler.domain_owner" -> {
                assignOnDomain(user, domainId, "xhandler.domain_owner");
                assignRoles(user, domainId, INSIDE_OWNER);
            }
            case "xhandler.domain_admin" -> {
                assignOnDomain(user, domainId, "xhandler.domain_viewer");
                assignRoles(user, domainId, INSIDE_OWNER);
            }
            case "xhandler.domain_operator" -> {
                assignOnDomain(user, domainId, "xhandler.domain_viewer");
                assignRoles(user, domainId, INSIDE_OPERATOR);
            }
            case "xhandler.domain_viewer" -> {
                assignOnDomain(user, domainId, "xhandler.domain_viewer");
                assignRoles(user, domainId, INSIDE_VIEWER);
            }
            default -> assign(userId(user), Map.of("role", role, "domain", "/xhandler/default/api/v1/domains/" + nameOf(domainId) + "/"));
        }
    }

    /** A name no other run uses (the database outlives test runs). */
    public static String randomName(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    /** A domain's own endpoint ({@code /xhandler/default/api/v1/domains/<name>}) from its API base ({@code /xhandler/<name>/api/v1}). */
    public static String self(String base) {
        String name = base.substring("/xhandler/".length(), base.length() - "/api/v1".length());
        UUID id = NAMES.entrySet().stream().filter(e -> e.getValue().equals(name)).map(Map.Entry::getKey).findFirst()
                .orElseThrow(() -> new IllegalStateException("unknown domain " + name + ": create it through Api"));
        // pulp's pulp_href: by pk, under the default domain
        return domainHref(id);
    }

    /** {@code /xhandler/<name>/api/v1}: a domain's API base. */
    public static String domainApi(String name) {
        return "/xhandler/" + name + "/api/v1";
    }
}
