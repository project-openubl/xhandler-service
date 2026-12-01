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
    void exporters_export_every_document_as_pulpcore_exporters() throws Exception {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        UUID company = companies.verified(domain, "fake");
        docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted"));
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";

        // pulpcore's exporters declare no access policy: superuser only
        as("alice").body(Map.of("name", "respaldo")).post(base + "/exporters/xhandler/domain").then().statusCode(403);
        String exporter = as("olga").body(Map.of("name", "respaldo")).post(base + "/exporters/xhandler/domain").then().statusCode(201)
                .body("name", equalTo("respaldo")).body("last_export", org.hamcrest.Matchers.nullValue()).extract().path("xh_href");
        as("olga").body(Map.of("name", "respaldo")).post(base + "/exporters/xhandler/domain").then().statusCode(400).body("name[0]",
                org.hamcrest.Matchers.containsString("Ya existe"));
        as("olga").queryParam("name__icontains", "RESPAL").get(base + "/exporters/xhandler/domain").then().statusCode(200).body("count",
                equalTo(1));

        // An export is a task holding the exporter; its created resource is the export
        String task = as("olga").post(exporter + "exports").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("olga", task));
        String export = as("olga").get(task).then().extract().path("created_resources[0]");
        String body = as("olga").get(export).then().statusCode(200)
                .body("task", equalTo(task))
                .body("exported_resources[0]", equalTo(Api.domainHref(domain)))
                .body("output_file_info.keySet()", hasItem("indice.zip"))
                .body("output_file_info.'indice.zip'.keySet()", containsInAnyOrder("size", "documents"))
                .extract().asString();
        // Files by name and size, never the internal storage key
        assertTrue(!body.contains("\"ref\"") && !body.contains("domain/" + domain), body);
        String part = as("olga").get(export).then().extract().jsonPath().<String, Object>getMap("output_file_info").keySet().stream()
                .filter(n -> !"indice.zip".equals(n)).findFirst().orElseThrow();
        List<String> names = entries(as("olga").get(export + "files/" + part).then().statusCode(200).extract().asByteArray());
        assertTrue(names.stream().anyMatch(n -> n.endsWith(".xml")) && names.stream().anyMatch(n -> n.endsWith(".json"))
                && names.stream().anyMatch(n -> n.endsWith(".pdf")), names.toString());
        // Named like SUNAT, with the issuer's RUC: two companies never collide
        String ruc = as("alice").get(base + "/companies/" + company).then().extract().path("ruc");
        assertTrue(names.stream().anyMatch(n -> n.startsWith("fake/" + ruc + "-01-")), names.toString());
        as("olga").get(exporter).then().statusCode(200).body("last_export", equalTo(export));

        // Renames are tasks (nothing to change is a 200), as pulp's AsyncUpdateMixin; deleting is a task too
        as("olga").body(Map.of("name", "respaldo")).patch(exporter).then().statusCode(200).body("name", equalTo("respaldo"));
        String rename = as("olga").body(Map.of("name", "respaldo-2")).patch(exporter).then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("olga", rename));
        as("olga").get(exporter).then().body("name", equalTo("respaldo-2"));
        as("olga").delete(export).then().statusCode(204);
        as("olga").get(export).then().statusCode(404);
        String deletion = as("olga").delete(exporter).then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("olga", deletion));
        as("olga").get(exporter).then().statusCode(404);
    }

    @Test
    void orphan_cleanup_deletes_unreferenced_files_older_than_the_protection_time() {
        UUID domain = newDomain(randomDomainName());
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        UUID company = companies.verified(domain, "fake");
        String referenced = docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted")).marker();
        String orphan = files.put(domain, ("huérfano " + UUID.randomUUID()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).key();

        // Superuser only, as pulp's orphans/cleanup (no access policy)
        as("alice").body(Map.of()).post(base + "/orphans/cleanup").then().statusCode(403);
        as("olga").body(Map.of("orphan_protection_time", -1)).post(base + "/orphans/cleanup").then().statusCode(400);
        // Within the protection time nothing goes
        String kept = as("olga").body(Map.of()).post(base + "/orphans/cleanup").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("olga", kept));
        assertTrue(files.list(io.github.projectopenubl.xhandler.files.FileStore.keyOf(domain, "")).contains(orphan));

        String task = as("olga").body(Map.of("orphan_protection_time", 0)).post(base + "/orphans/cleanup").then().statusCode(202)
                .extract().path("task");
        assertEquals("completed", Api.awaitTask("olga", task));
        List<String> left = files.list(io.github.projectopenubl.xhandler.files.FileStore.keyOf(domain, ""));
        assertTrue(!left.contains(orphan), "the unreferenced file is gone");
        assertTrue(!left.isEmpty(), "the document's files stay: " + referenced);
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
