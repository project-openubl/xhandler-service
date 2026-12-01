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
        UUID domain = Api.idOfHref(as("alice").body(DomainTest.domain(name, Map.of())).post("/xhandler/default/api/v1/domains").then().statusCode(201)
                .extract().path("xh_href"));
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
    void an_empty_domain_is_deleted_by_a_task_as_in_pulpcore() {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        files.put(domain, "un archivo".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        // Owners only: an admin can't
        Api.grant("alice", domain, "xhandler.domain_admin", "dave");
        as("dave").delete(Api.self(base)).then().statusCode(403);

        // Always a task, as pulp's AsyncRemoveMixin: while companies remain it fails (pulp's PROTECT foreign keys)
        UUID company = Api.createCompany("alice", domain, Api.randomRuc());
        String refused = as("alice").delete(Api.self(base)).then().statusCode(202).extract().path("task");
        assertEquals("failed", Api.awaitTask("alice", refused));
        as("alice").get(refused).then().body("error.error_code", equalTo("XH0029"))
                .body("error.description", org.hamcrest.Matchers.containsString("aún tiene empresas"));
        as("alice").get(Api.self(base)).then().statusCode(200);
        String companyTask = as("alice").delete(base + "/companies/" + company).then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", companyTask));

        // Without companies the task deletes it for good, as pulpcore: no row of it is left, the domain's own included
        String task = as("alice").delete(Api.self(base)).then().statusCode(202).body("task", org.hamcrest.Matchers.notNullValue()).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", task));
        as("alice").get(Api.self(base)).then().statusCode(404);
        as("alice").queryParam("name", name).get("/xhandler/default/api/v1/domains").then().statusCode(200).body("results.name", not(hasItem(name)));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.domain WHERE id = :p", domain));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.company WHERE domain_id = :p", domain));
        assertTrue(files.list(io.github.projectopenubl.xhandler.files.FileStore.keyOf(domain, "")).isEmpty(), "every file of the domain is gone");
        // Its name is released
        as("alice").body(DomainTest.domain(name, Map.of())).post("/xhandler/default/api/v1/domains").then().statusCode(201);
    }

    @Test
    void company_deletions_whose_task_is_gone_are_enqueued_again() {
        // A deleted company with no task (it failed, or the pod died); domains have no recovery, as pulpcore
        UUID kept = newDomain(randomDomainName());
        UUID company = companies.verified(kept, "fake");
        sql("UPDATE xhandler.company SET deleted_at = now(), active = false WHERE id = :c AND domain_id = :t", Map.of("t", kept, "c", company));

        recovery.run(new io.github.projectopenubl.xhandler.jobs.JobContext(UUID.randomUUID(), null, "operations.recover", 1,
                new tools.jackson.databind.json.JsonMapper().createObjectNode(), null, () -> false));

        await().atMost(Duration.ofSeconds(30)).until(() -> count(kept, "SELECT count(*) FROM xhandler.company WHERE id = :p", company) == 0);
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
