package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.Api;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomDomainName;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.projectopenubl.xhandler.xml.EngineStub;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Domain exports, permanent domain deletion (as pulpcore) and health metrics. */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class DataProtectionTest {

    @Inject
    TestCompanies companies;

    @Inject
    TestDocuments docs;



    @Inject
    EntityManager em;

    @Inject
    io.github.projectopenubl.xhandler.jobs.handlers.RecoveryJob recovery;

    @Inject
    io.github.projectopenubl.xhandler.files.FileStore files;

    @AfterEach
    void tearDown() {
        EngineStub.reset();
    }


    /** A fresh domain with alice as owner. */
    UUID newDomain(String name) {
        Api.canCreateDomains("alice");
        UUID domain = UUID.fromString(as("alice").body(Map.of("name", name)).post("/xhandler/default/api/v1/domains").then().statusCode(201)
                .extract().path("id"));
        Api.named(domain, name);
        Api.assignRoles("alice", domain, Api.INSIDE_OWNER);
        return domain;
    }

    void sql(String statement, Map<String, Object> params) {
        QuarkusTransaction.requiringNew().run(() -> {
            em.createNativeQuery("SELECT set_config('app.domain_id', :t, true)").setParameter("t", params.get("t").toString()).getSingleResult();
            var query = em.createNativeStatement(statement);
            params.forEach(query::setParameter);
            query.execute();
        });
    }

    @Test
    void a_domain_exports_every_document() throws Exception {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        UUID company = companies.verified(domain, "fake");
        docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted"));
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        String exportTask = as("alice").post(base + "/exports").then().statusCode(202).extract().path("task");
        String export = Api.createdResourceId("alice", exportTask);
        as("alice").post(base + "/exports").then().statusCode(409);
        await().atMost(Duration.ofSeconds(30)).until(() -> "done".equals(
                as("alice").get(base + "/exports").then().extract().path("find { it.id == '" + export + "' }.status")));
        // Parts carry their name, size and count, never the internal storage key
        String listed = as("alice").get(base + "/exports").then().statusCode(200)
                .body("find { it.id == '" + export + "' }.parts[0].keySet()", containsInAnyOrder("name", "size", "documents"))
                .body("find { it.id == '" + export + "' }.parts[0].name", equalTo("indice.zip"))
                .extract().asString();
        assertTrue(!listed.contains("\"ref\"") && !listed.contains("domain/" + domain), listed);
        List<String> names = entries(as("alice").get(base + "/exports/" + export + "/parts/1").then().statusCode(200).extract().asByteArray());
        assertTrue(names.stream().anyMatch(n -> n.endsWith(".xml")) && names.stream().anyMatch(n -> n.endsWith(".json"))
                && names.stream().anyMatch(n -> n.endsWith(".pdf")), names.toString());
        // Named like SUNAT, with the issuer's RUC: two companies never collide
        String ruc = as("alice").get(base + "/companies/" + company).then().extract().path("ruc");
        assertTrue(names.stream().anyMatch(n -> n.startsWith("fake/" + ruc + "-01-")), names.toString());
    }

    @Test
    void an_empty_domain_is_deleted_at_once_as_in_pulpcore() {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        files.put(domain, "un archivo".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        // Owners only: an admin can't
        Api.grant("alice", domain, "xhandler.domain_admin", "dave");
        as("dave").delete(Api.self(base)).then().statusCode(403);

        // Refused while it has companies (pulpcore's protected repositories); deleting them first lets it go
        String ruc = Api.randomRuc();
        UUID company = Api.createCompany("alice", domain, ruc);
        as("alice").delete(Api.self(base)).then().statusCode(409).body(org.hamcrest.Matchers.containsString("El dominio aún tiene empresas: elimínelas primero."));
        as("alice").delete(base + "/companies/" + company).then().statusCode(202);

        // Asynchronous, as pulpcore: 202 while a job deletes it, and its pages are gone at once
        as("alice").delete(Api.self(base)).then().statusCode(202).body("task", org.hamcrest.Matchers.notNullValue());
        as("alice").delete(Api.self(base)).then().statusCode(404);
        await().atMost(Duration.ofSeconds(30)).until(() -> as("alice").get(Api.self(base)).then().extract().statusCode() == 404);
        as("alice").queryParam("name", name).get("/xhandler/default/api/v1/domains").then().statusCode(200).body("results.name", not(hasItem(name)));
        // For good, as pulpcore: no row of it is left, the domain's own included
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.domain WHERE id = :p", domain));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.company WHERE domain_id = :p", domain));
        assertTrue(files.list(io.github.projectopenubl.xhandler.files.FileStore.keyOf(domain, "")).isEmpty(), "every file of the domain is gone");
        // Its name is released
        as("alice").body(Map.of("name", name)).post("/xhandler/default/api/v1/domains").then().statusCode(201);
    }

    @Test
    void a_deleting_domain_is_listed_as_such_and_its_pages_are_gone() {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        // Marked deleting without a job, so nothing removes it under the test
        sql("UPDATE xhandler.domain SET status = 'deleting' WHERE id = :t", Map.of("t", domain));

        as("alice").queryParam("name", name).get("/xhandler/default/api/v1/domains").then().statusCode(200)
                .body("results[0].status", equalTo("deleting"));
        as("alice").get("/xhandler/default/api/v1/domains/" + name).then().statusCode(404);
        as("alice").body(Map.of("ruc", Api.randomRuc(), "razon_social", "X")).post("/xhandler/" + name + "/api/v1/companies")
                .then().statusCode(404);
    }

    @Test
    void a_domain_with_companies_is_not_deleted() {
        UUID domain = newDomain(randomDomainName());
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        UUID company = companies.verified(domain, "fake");
        docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted"));
        // A deactivated company still holds the domain
        as("alice").post(base + "/companies/" + company + "/deactivate").then().statusCode(200);
        as("alice").delete(Api.self(base)).then().statusCode(409).body(org.hamcrest.Matchers.containsString("El dominio aún tiene empresas: elimínelas primero."));
        // Once its company (with its documents) is deleted, the domain can go too
        as("alice").delete(base + "/companies/" + company).then().statusCode(202);
        as("alice").delete(Api.self(base)).then().statusCode(202).body("task", org.hamcrest.Matchers.notNullValue());
        await().atMost(Duration.ofSeconds(30)).until(() -> count(domain, "SELECT count(*) FROM xhandler.domain WHERE id = :p", domain) == 0);

    }

    @Test
    void deletions_whose_job_is_gone_are_enqueued_again() {
        // A deleting domain and a deleted company with no job (it failed, or the pod died)
        UUID domain = newDomain(randomDomainName());
        sql("UPDATE xhandler.domain SET status = 'deleting' WHERE id = :t", Map.of("t", domain));
        UUID kept = newDomain(randomDomainName());
        UUID company = companies.verified(kept, "fake");
        sql("UPDATE xhandler.company SET deleted_at = now(), active = false WHERE id = :c AND domain_id = :t", Map.of("t", kept, "c", company));

        recovery.run(new io.github.projectopenubl.xhandler.jobs.JobContext(UUID.randomUUID(), null, "operations.recover", 1,
                new tools.jackson.databind.json.JsonMapper().createObjectNode(), null, () -> false));

        await().atMost(Duration.ofSeconds(30)).until(() -> count(domain, "SELECT count(*) FROM xhandler.domain WHERE id = :p", domain) == 0
                && count(kept, "SELECT count(*) FROM xhandler.company WHERE id = :p", company) == 0);
        assertEquals(1, count(kept, "SELECT count(*) FROM xhandler.domain WHERE id = :p", kept));
    }

    @Test
    void health_metrics_are_exposed() {
        String metrics = given().get("/q/metrics").then().statusCode(200).extract().asString();
        assertTrue(metrics.contains("xhandler_documents_exception") && metrics.contains("xhandler_jobs_oldest_waiting_seconds"), "SLO gauges");
    }

    /** Counts with the domain opened, as row-level security requires. */
    long count(UUID domain, String sql, UUID param) {
        return QuarkusTransaction.requiringNew().call(() -> {
            em.createNativeQuery("SELECT set_config('app.domain_id', :t, true)").setParameter("t", domain.toString()).getSingleResult();
            return ((Number) em.createNativeQuery(sql).setParameter("p", param).getSingleResult()).longValue();
        });
    }

    static List<String> entries(byte[] zip) throws Exception {
        List<String> names = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                names.add(e.getName());
            }
        }
        return names;
    }
}
