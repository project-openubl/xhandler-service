package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.Api;
import static io.github.projectopenubl.xhandler.Api.nameOf;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;

import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Endpoints the console needed (DESIGN.md §12, §21.3): members, domain settings, series, branding, SIRE, reads, filters. */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class ConsoleApiTest {

    @Inject
    TestCompanies companies;

    @Inject
    TestDocuments docs;

    @Inject
    DomainAccess access;

    @Inject
    EntityManager em;

    @AfterEach
    void tearDown() {
        EngineStub.reset();
    }

    /** A fresh domain owned by alice. */
    static UUID newDomain() {
        return Api.createDomain("alice", "Consola");
    }

    static String subject(String user) {
        String token = new KeycloakTestClient().getAccessToken(user);
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        int i = payload.indexOf("\"sub\":\"") + 7;
        return payload.substring(i, payload.indexOf('"', i));
    }

    @Test
    void admins_change_and_remove_members_but_a_domain_keeps_an_owner() {
        UUID domain = newDomain();
        String base = "/api/v1/domains/" + nameOf(domain) + "/members";
        String alice = as("alice").get(base).then().statusCode(200).extract().path("find { it.role == 'owner' }.id");
        String dave = as("alice").body(Map.of("kind", "user", "subject", subject("dave"), "role", "admin")).post(base)
                .then().statusCode(201).extract().path("id");

        // Owners are changed by owners only, and the last one stays
        as("dave").body(Map.of("role", "viewer")).put(base + "/" + alice).then().statusCode(403).body("kind", equalTo("owner_required"));
        as("dave").delete(base + "/" + alice).then().statusCode(403);
        as("alice").body(Map.of("role", "admin")).put(base + "/" + alice).then().statusCode(409).body("kind", equalTo("last_owner"));
        as("alice").delete(base + "/" + alice).then().statusCode(409).body("kind", equalTo("last_owner"));
        // Owner is never granted through the API
        as("alice").body(Map.of("role", "owner")).put(base + "/" + dave).then().statusCode(422);

        as("alice").body(Map.of("role", "viewer")).put(base + "/" + dave).then().statusCode(200).body("role", equalTo("viewer"));
        as("dave").get(base).then().statusCode(403);
        as("dave").get("/api/v1/domains/" + nameOf(domain)).then().statusCode(200);

        as("alice").delete(base + "/" + dave).then().statusCode(204);
        as("dave").get("/api/v1/domains/" + nameOf(domain)).then().statusCode(404);
        as("alice").delete(base + "/" + dave).then().statusCode(404);
        // Another domain's members are invisible
        as("alice").delete("/api/v1/domains/" + nameOf(newDomain()) + "/members/" + alice).then().statusCode(404);
    }

    @Test
    void member_creates_replay_with_an_idempotency_key() {
        UUID domain = newDomain();
        String base = "/api/v1/domains/" + nameOf(domain) + "/members";
        String key = UUID.randomUUID().toString();
        Map<String, String> dave = Map.of("kind", "user", "subject", subject("dave"), "role", "operator");
        String first = as("alice").header("Idempotency-Key", key).body(dave).post(base).then().statusCode(201).extract().path("id");
        as("alice").header("Idempotency-Key", key).body(dave).post(base).then().statusCode(201).body("id", equalTo(first));
        as("alice").header("Idempotency-Key", key).body(Map.of("kind", "user", "subject", "otro", "role", "viewer")).post(base)
                .then().statusCode(422).body("kind", equalTo("idempotency_key_reused"));
        // Without a key a second add is a conflict
        as("alice").body(dave).post(base).then().statusCode(409).body("kind", equalTo("member_exists"));
        // An operator can't use a key to get past the role check
        as("dave").header("Idempotency-Key", UUID.randomUUID().toString()).body(Map.of("kind", "client", "subject", "x", "role", "viewer"))
                .post(base).then().statusCode(403);
    }

    @Test
    void admins_rename_the_domain_and_read_its_notification_email() {
        UUID domain = newDomain();
        String renamed = Api.randomDomainName();
        as("alice").body(Map.of("name", renamed, "description", "  Nombre nuevo  ")).put("/api/v1/domains/" + nameOf(domain)).then()
                .statusCode(200).body("name", equalTo(renamed)).body("description", equalTo("Nombre nuevo"));
        Api.named(domain, renamed);
        String base = "/api/v1/domains/" + renamed;
        as("alice").get(base).then().body("description", equalTo("Nombre nuevo"));
        as("alice").get("/api/v1/domains").then().body("find { it.id == '" + domain + "' }.description", equalTo("Nombre nuevo"));
        as("alice").body(Map.of("name", " ")).put(base).then().statusCode(422);

        as("alice").get(base + "/notification-settings").then().statusCode(200).body("notification_email", nullValue());
        as("alice").body(Map.of("notification_email", "avisos@example.com")).put(base + "/notification-settings").then().statusCode(200)
                .body("notification_email", equalTo("avisos@example.com"));
        as("alice").get(base + "/notification-settings").then().body("notification_email", equalTo("avisos@example.com"));

        // Viewers read, but don't rename
        as("alice").body(Map.of("kind", "user", "subject", subject("dave"), "role", "viewer")).post(base + "/members").then().statusCode(201);
        as("dave").get(base + "/notification-settings").then().statusCode(200);
        as("dave").body(Map.of("name", Api.randomDomainName())).put(base).then().statusCode(403);
    }

    @Test
    void series_move_forward_only_and_a_deactivated_series_refuses_emits() {
        UUID domain = newDomain();
        UUID company = companies.verified(domain, "fake");
        String base = "/api/v1/domains/" + nameOf(domain) + "/companies/" + company;
        String series = as("alice").get(base + "/series").then().statusCode(200).extract().path("find { it.serie == 'F001' }.id");

        as("alice").body(invoice()).post(base + "/documents").then().statusCode(201).body("serie_numero", equalTo("F001-1"));
        // Numbers already used are never reused
        as("alice").body(Map.of("next_number", 1)).put(base + "/series/" + series).then().statusCode(409)
                .body("kind", equalTo("series_number_used"));
        as("alice").body(Map.of("next_number", 500)).put(base + "/series/" + series).then().statusCode(200)
                .body("next_number", equalTo(500)).body("active", equalTo(true));
        as("alice").body(invoice()).post(base + "/documents").then().statusCode(201).body("serie_numero", equalTo("F001-500"));

        as("alice").body(Map.of("active", false)).put(base + "/series/" + series).then().statusCode(200).body("active", equalTo(false));
        as("alice").body(invoice()).post(base + "/documents").then().statusCode(422).body("kind", equalTo("series_not_found"));
        as("alice").body(Map.of("active", true)).put(base + "/series/" + series).then().statusCode(200);
        as("alice").body(invoice()).post(base + "/documents").then().statusCode(201).body("serie_numero", equalTo("F001-501"));

        as("alice").body(Map.of("next_number", 0)).put(base + "/series/" + series).then().statusCode(422);
        as("alice").body(Map.of("active", false)).put(base + "/series/" + UUID.randomUUID()).then().statusCode(404);
    }

    @Test
    void company_and_series_creates_replay_with_an_idempotency_key() {
        UUID domain = newDomain();
        String base = "/api/v1/domains/" + nameOf(domain) + "/companies";
        String key = UUID.randomUUID().toString();
        Map<String, String> company = Map.of("ruc", randomRuc(), "razon_social", "Empresa idempotente");
        String id = as("alice").header("Idempotency-Key", key).body(company).post(base).then().statusCode(201).extract().path("id");
        as("alice").header("Idempotency-Key", key).body(company).post(base).then().statusCode(201).body("id", equalTo(id));
        as("alice").get(base).then().body("items.id", hasSize(1));

        String seriesKey = UUID.randomUUID().toString();
        Map<String, Object> series = Map.of("tipo_comprobante", "01", "serie", "F777");
        String created = as("alice").header("Idempotency-Key", seriesKey).body(series).post(base + "/" + id + "/series")
                .then().statusCode(201).extract().path("id");
        as("alice").header("Idempotency-Key", seriesKey).body(series).post(base + "/" + id + "/series")
                .then().statusCode(201).body("id", equalTo(created));
        // The same key for a different create is refused
        as("alice").header("Idempotency-Key", seriesKey).body(company).post(base).then().statusCode(422);
    }

    @Test
    void the_company_view_returns_its_email_texts() {
        UUID domain = newDomain();
        UUID company = companies.verified(domain, "fake");
        String base = "/api/v1/domains/" + nameOf(domain) + "/companies/" + company;
        as("alice").get(base).then().statusCode(200).body("email_subject", nullValue()).body("email_body", nullValue());
        as("alice").body(Map.of("email_subject", "Su comprobante {serie_numero}", "email_body", "Gracias por su compra."))
                .put(base + "/settings").then().statusCode(200).body("email_subject", equalTo("Su comprobante {serie_numero}"));
        as("alice").get(base).then().body("email_subject", equalTo("Su comprobante {serie_numero}"))
                .body("email_body", equalTo("Gracias por su compra."));
    }

    @Test
    void sire_periods_are_listed_latest_first() {
        UUID domain = newDomain();
        UUID company = companies.verified(domain, "fake");
        QuarkusTransaction.requiringNew().run(() -> {
            access.enterAsPlatform(domain);
            for (String[] p : List.of(new String[] {"rvie", "202601"}, new String[] {"rce", "202602"}, new String[] {"rvie", "202602"})) {
                em.createNativeStatement("""
                                INSERT INTO xhandler.sire_period (id, domain_id, company_id, sunat_env, book, period, status, requested_by)
                                VALUES (gen_random_uuid(), :t, :c, 'fake', :b, :p, 'requested', 'test')""")
                        .setParameter("t", domain).setParameter("c", company).setParameter("b", p[0]).setParameter("p", p[1]).execute();
            }
        });
        String base = "/api/v1/domains/" + nameOf(domain) + "/companies/" + company + "/sire";
        as("alice").get(base).then().statusCode(200).body("items.period", contains("202602", "202602", "202601"))
                .body("items.book", contains("rce", "rvie", "rvie")).body("items[0].status", equalTo("requested"));
        as("alice").get(base + "?book=rvie&limit=1").then().statusCode(200).body("items.period", contains("202602")).body("limit", equalTo(1));
        as("alice").get(base + "?book=otro").then().statusCode(422);
        as("alice").get(base + "/rvie/202601").then().statusCode(200).body("book", equalTo("rvie"));
        as("bob").get(base).then().statusCode(404);
    }

    @Test
    void webhooks_are_read_by_id_and_creates_replay_without_the_secret() throws Exception {
        try (var receiver = new io.github.projectopenubl.xhandler.resources.WebhookReceiver()) {
            webhooks(receiver.url());
        }
    }

    void webhooks(String url) {
        UUID domain = newDomain();
        companies.verified(domain, "fake");
        String base = "/api/v1/domains/" + nameOf(domain) + "/webhooks";
        String key = UUID.randomUUID().toString();
        Map<String, Object> webhook = Map.of("url", url, "events", List.of("document.*"));
        String id = as("alice").header("Idempotency-Key", key).body(webhook).post(base).then().statusCode(201)
                .body("secret", startsWith("whsec_")).extract().path("id");
        // The secret is shown once: the replay doesn't carry it
        as("alice").header("Idempotency-Key", key).body(webhook).post(base).then().statusCode(201)
                .body("id", equalTo(id)).body("secret", nullValue());
        as("alice").get(base).then().body("id", hasSize(1));

        as("alice").get(base + "/" + id).then().statusCode(200).body("url", equalTo(url))
                .body("events", contains("document.*")).body("secret", nullValue());
        as("alice").delete(base + "/" + id).then().statusCode(204);
        as("alice").get(base + "/" + id).then().statusCode(404);
        as("bob").get(base + "/" + id).then().statusCode(404);
    }

    @Test
    void documents_are_filtered_by_buyer() {
        UUID domain = newDomain();
        UUID company = companies.verified(domain, "fake");
        String dni = String.valueOf(10_000_000 + ThreadLocalRandom.current().nextInt(89_999_999));
        String mine = docs.pending(domain, company, "fake:invoice", d -> {
            d.setCustomerTipo("1");
            d.setCustomerNumero(dni);
            d.setCustomerNombre("Juana 100% Pérez");
        }).id().toString();
        String other = docs.pending(domain, company, "fake:invoice", d -> {
            d.setCustomerTipo("6");
            d.setCustomerNumero("20100000001");
            d.setCustomerNombre("Juanito SAC");
        }).id().toString();
        String base = "/api/v1/domains/" + nameOf(domain) + "/documents";

        as("alice").queryParam("customer_numero", dni).get(base).then().statusCode(200).body("items.id", contains(mine));
        as("alice").queryParam("customer_nombre", "juan").get(base).then().body("items.id", hasItems(mine, other));
        as("alice").queryParam("customer_nombre", "JUANA 100%").get(base).then().body("items.id", contains(mine));
        // LIKE wildcards in the term are literal
        as("alice").queryParam("customer_nombre", "juan_").get(base).then().body("items.id", hasSize(0));
        as("alice").queryParam("customer_nombre", "pérez").get(base).then().body("items.id", not(hasItem(mine)));
    }

    @Test
    void status_reports_sunat_per_environment() {
        given().get("/api/v1/status").then().statusCode(200)
                .body("sunat.environment", contains("production", "beta", "fake"))
                .body("sunat.find { it.environment == 'beta' }.available", notNullValue())
                .body("sunat.find { it.environment == 'beta' }.endpoints", notNullValue());
    }

    static Map<String, Object> invoice() {
        Map<String, Object> spec = new HashMap<>(Map.of(
                "cliente", Map.of("tipo_documento_identidad", "6", "numero_documento_identidad", "12121212121", "nombre", "Cliente SAC"),
                "detalles", List.of(Map.of("descripcion", "Item", "cantidad", 10, "precio", 100))));
        return Map.of("document", Map.of("kind", "Invoice", "spec", spec));
    }
}
