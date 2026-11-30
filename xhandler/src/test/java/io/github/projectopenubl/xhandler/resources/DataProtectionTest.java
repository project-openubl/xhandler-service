package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.Api;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomDomainName;

import io.github.projectopenubl.xhandler.jobs.handlers.DomainDeletionJob;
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
import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.handlers.RetentionPurge;

import tools.jackson.databind.json.JsonMapper;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** P11: export and exit, deletion with evidence, retention, health metrics. */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class DataProtectionTest {

    @Inject
    TestCompanies companies;

    @Inject
    TestDocuments docs;

    @Inject
    DomainDeletionJob deletion;

    @Inject
    RetentionPurge retention;

    @Inject
    EntityManager em;

    @Inject
    io.github.projectopenubl.xhandler.files.FileStore files;

    @AfterEach
    void tearDown() {
        EngineStub.reset();
    }

    static JobContext context(String name) {
        return new JobContext(UUID.randomUUID(), null, name, 1, new JsonMapper().createObjectNode(), null, () -> false);
    }

    /** A fresh domain with alice as owner. */
    UUID newDomain(String name) {
        UUID domain = UUID.fromString(as("alice").body(Map.of("name", name)).post("/api/v1/domains").then().statusCode(201)
                .extract().path("id"));
        Api.named(domain, name);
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
    void a_domain_exports_leaves_and_is_deleted_with_evidence() throws Exception {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        UUID company = companies.verified(domain, "fake");
        UUID old = docs.pending(domain, company, "fake:bill", d -> {
            d.setStatus("accepted");
            d.setFechaEmision(LocalDate.of(2012, 3, 1));
        }).id();
        UUID current = docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted")).id();

        // Retention: with 10 years, the 2012 document goes and today's stays; an audit hold keeps everything
        as("olga").body(Map.of("audit_hold", true)).put("/api/admin/v1/data-protection/domains/" + nameOf(domain) + "/audit-hold").then().statusCode(200);
        retention.run(context("retention.purge"));
        assertEquals(2, count(domain, "SELECT count(*) FROM xhandler.document WHERE domain_id = :p", domain));
        as("olga").body(Map.of("audit_hold", false)).put("/api/admin/v1/data-protection/domains/" + nameOf(domain) + "/audit-hold").then().statusCode(200);
        retention.run(context("retention.purge"));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.document WHERE id = :p", old));
        assertEquals(1, count(domain, "SELECT count(*) FROM xhandler.document WHERE id = :p", current));

        // Exit waits for documents still going to SUNAT
        String base = "/api/v1/domains/" + nameOf(domain);
        UUID pending = docs.pending(domain, company, "fake:bill", d -> d.setHoldReason("operator")).id();
        as("alice").body(Map.of("confirm_name", name)).post(base + "/exit").then().statusCode(409).body("kind", equalTo("pending_documents"));
        docs.update(domain, pending, d -> d.setStatus("accepted"));
        // and needs a fresh export (one an hour) and the name typed
        as("alice").body(Map.of("confirm_name", name)).post(base + "/exit").then().statusCode(409).body("kind", equalTo("export_required"));
        String export = as("alice").post(base + "/exports").then().statusCode(202)
                .body("keySet()", containsInAnyOrder("id", "status", "parts", "documents", "detail", "created_at", "done_at"))
                .extract().path("id");
        as("alice").post(base + "/exports").then().statusCode(409).body("kind", equalTo("export_in_progress"));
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
        as("alice").body(Map.of("confirm_name", "otro")).post(base + "/exit").then().statusCode(422);
        as("alice").body(Map.of("confirm_name", name)).post(base + "/exit").then().statusCode(200).body("status", equalTo("exited"));
        // Exited: still readable (exports) but no new documents
        as("alice").get(base + "/exports").then().statusCode(200);
        as("alice").body(Map.of("document", Map.of("kind", "Invoice", "spec", Map.of("cliente", Map.of("tipo_documento_identidad", "6",
                        "numero_documento_identidad", "20111111111", "nombre", "X"), "detalles", List.of()))))
                .post(base + "/companies/" + company + "/documents").then().statusCode(409).body("kind", equalTo("domain_exited"));

        // After the exit period its data is deleted, with evidence
        sql("UPDATE xhandler.domain SET delete_after = now() - interval '1 day' WHERE id = :t", Map.of("t", domain));
        deletion.run(context("domains.exit-deletion"));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.document WHERE domain_id = :p", domain));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.company WHERE domain_id = :p", domain));
        assertEquals(1, count(domain, "SELECT count(*) FROM xhandler.domain_deletion WHERE domain_id = :p", domain));
        assertEquals(1, count(domain, "SELECT count(*) FROM xhandler.domain WHERE id = :p AND deleted_at IS NOT NULL", domain));
        assertTrue(files.list(io.github.projectopenubl.xhandler.files.FileStore.keyOf(domain, "")).isEmpty(), "every file of the domain is gone");
        assertEquals("deleted-" + domain, QuarkusTransaction.requiringNew().call(() -> {
            em.createNativeQuery("SELECT set_config('app.domain_id', :t, true)").setParameter("t", domain.toString()).getSingleResult();
            return (String) em.createNativeQuery("SELECT name FROM xhandler.domain WHERE id = :p").setParameter("p", domain).getSingleResult();
        }));
        // Its name is released: the old path is gone and the name can be taken again
        as("olga").post("/api/admin/v1/data-protection/domains/" + nameOf(domain) + "/exit/cancel").then().statusCode(404);
        as("alice").get(base).then().statusCode(404);
        as("alice").body(Map.of("name", name)).post("/api/v1/domains").then().statusCode(201);
    }

    @Test
    void an_empty_domain_is_deleted_at_once_as_in_pulpcore() {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        String base = "/api/v1/domains/" + nameOf(domain);
        files.put(domain, "un archivo".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        // Owners only: an admin can't
        Api.grant("alice", domain, "xhandler.domain_admin", "dave");
        as("dave").delete(base).then().statusCode(403);

        // Refused while it has companies; one without documents is deleted first
        String ruc = Api.randomRuc();
        UUID company = Api.createCompany("alice", domain, ruc);
        as("alice").delete(base).then().statusCode(409).body("kind", equalTo("domain_has_companies"));
        as("alice").delete(base + "/companies/" + company).then().statusCode(204);

        // Asynchronous, as pulpcore: 202 while a job deletes it, and its pages are gone at once
        as("alice").delete(base).then().statusCode(202).body("status", equalTo("deleting"));
        as("alice").delete(base).then().statusCode(404);
        await().atMost(Duration.ofSeconds(30)).until(() -> as("alice").get(base).then().extract().statusCode() == 404);
        as("alice").get("/api/v1/domains").then().statusCode(200).body("name", not(hasItem(name)));
        assertEquals(1, count(domain, "SELECT count(*) FROM xhandler.domain_deletion WHERE domain_id = :p", domain));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.company WHERE domain_id = :p", domain));
        assertTrue(files.list(io.github.projectopenubl.xhandler.files.FileStore.keyOf(domain, "")).isEmpty(), "every file of the domain is gone");
        // Its name is released
        as("alice").body(Map.of("name", name)).post("/api/v1/domains").then().statusCode(201);
    }

    @Test
    void a_deleting_domain_is_listed_as_such_and_its_pages_are_gone() {
        String name = randomDomainName();
        UUID domain = newDomain(name);
        // Deleting without a due date, so no job removes it under the test
        sql("UPDATE xhandler.domain SET status = 'deleting' WHERE id = :t", Map.of("t", domain));

        as("alice").get("/api/v1/domains").then().statusCode(200)
                .body("find { it.name == '" + name + "' }.status", equalTo("deleting"));
        as("alice").get("/api/v1/domains/" + name).then().statusCode(404);
        as("alice").body(Map.of("ruc", Api.randomRuc(), "razon_social", "X")).post("/api/v1/domains/" + name + "/companies")
                .then().statusCode(404);
    }

    @Test
    void a_domain_with_documents_or_retained_is_not_deleted() {
        UUID domain = newDomain(randomDomainName());
        String base = "/api/v1/domains/" + nameOf(domain);
        UUID company = companies.verified(domain, "fake");
        docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted"));
        // Its company must keep its documents: deactivated, it still holds the domain
        as("alice").delete(base + "/companies/" + company).then().statusCode(409).body("kind", equalTo("company_has_documents"));
        as("alice").post(base + "/companies/" + company + "/deactivate").then().statusCode(200);
        as("alice").delete(base).then().statusCode(409).body("kind", equalTo("domain_has_companies"));

        UUID held = newDomain(randomDomainName());
        as("olga").body(Map.of("audit_hold", true)).put("/api/admin/v1/data-protection/domains/" + nameOf(held) + "/audit-hold")
                .then().statusCode(200);
        as("alice").delete("/api/v1/domains/" + nameOf(held)).then().statusCode(409).body("kind", equalTo("domain_retained"));
        as("alice").get("/api/v1/domains/" + nameOf(held)).then().statusCode(200);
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
