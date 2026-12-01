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
        List<Map<String, String>> domains = as(user).queryParam("ordering", "created_at").get("/xhandler/default/api/v1/domains")
                .then().statusCode(200).extract().path("results");
        domains.forEach(d -> NAMES.put(UUID.fromString(d.get("id")), d.get("name")));
        if (!domains.isEmpty()) {
            return UUID.fromString(domains.get(0).get("id"));
        }
        return createDomain(user, "Dominio de " + user);
    }

    /** A new domain with a random name, owned by {@code user}. */
    public static UUID createDomain(String user, String description) {
        canCreateDomains(user);
        String name = randomDomainName();
        String id = as(user).body(Map.of("name", name, "description", description)).post("/xhandler/default/api/v1/domains")
                .then().statusCode(201).extract().path("id");
        UUID domainId = UUID.fromString(id);
        NAMES.put(domainId, name);
        return domainId;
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
        if (status != 201 && status != 409) {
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

    /** {@code owner} gives {@code role} on the domain to {@code user}, mirroring the user first. */
    public static void grant(String owner, UUID domainId, String role, String user) {
        userId(user);
        as(owner).body(Map.of("role", role, "users", List.of(user))).post("/xhandler/default/api/v1/domains/" + nameOf(domainId) + "/roles/add")
                .then().statusCode(200);
    }

    /** A name no other run uses (the database outlives test runs). */
    public static String randomName(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    /** A domain's own endpoint ({@code /xhandler/default/api/v1/domains/<name>}) from its API base ({@code /xhandler/<name>/api/v1}). */
    public static String self(String base) {
        String name = base.substring("/xhandler/".length(), base.length() - "/api/v1".length());
        return "/xhandler/default/api/v1/domains/" + name;
    }

    /** {@code /xhandler/<name>/api/v1}: a domain's API base. */
    public static String domainApi(String name) {
        return "/xhandler/" + name + "/api/v1";
    }
}
