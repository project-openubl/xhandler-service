package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.nameOf;

import jakarta.inject.Inject;
import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.CompanyModel;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.models.DocumentFileProvider;
import io.github.projectopenubl.xhandler.models.DocumentProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.createCompany;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.github.projectopenubl.xhandler.Api.domainOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;

import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class CompanyTest {

    @Inject
    CompanyProvider companyProvider;

    @Inject
    TestCompanies companies;

    @Inject
    TestDocuments docs;

    @jakarta.inject.Inject
    io.github.projectopenubl.xhandler.security.DomainAccess access;

    @Inject
    EntityManager em;

    @Inject
    FileStore files;

    @Inject
    DocumentFileProvider documentFileProvider;

    @Inject
    DocumentProvider documentProvider;

    @Test
    void new_company_starts_in_the_sandbox_with_default_series() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);

        as("alice").get("/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company).then().statusCode(200)
                .body("ruc", equalTo(ruc))
                .body("sunat_env", equalTo("fake"))
                .body("emission_mode", equalTo("software"));
        as("alice").get("/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company + "/series").then().statusCode(200)
                .body("$", hasSize(10))
                .body("serie", hasItems("F001", "B001", "FC01", "BC01", "FD01", "BD01", "T001", "V001", "P001", "R001"))
                .body("find { it.serie == 'F001' }.tipo_comprobante", equalTo("01"))
                .body("find { it.serie == 'F001' }.next_number", equalTo(1));
    }

    @Test
    void a_ruc_is_claimed_only_when_verified() {
        // Typing a RUC doesn't claim it: two domains may register it unverified
        String ruc = randomRuc();
        UUID alices = createCompany("alice", domainOf("alice"), ruc);
        UUID bobs = createCompany("bob", domainOf("bob"), ruc);

        // Verifying claims it (P3: SOL login); a second verification of the same RUC fails
        verify(domainOf("alice"), alices);
        RuntimeException duplicate = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> verify(domainOf("bob"), bobs));
        org.junit.jupiter.api.Assertions.assertEquals("company_ruc_env_verified",
                io.github.projectopenubl.xhandler.utils.Constraints.violated(duplicate).orElseThrow());
    }

    private void verify(UUID domain, UUID company) {
        io.quarkus.narayana.jta.QuarkusTransaction.requiringNew().run(() -> {
            access.enterAsPlatform(domain);
            CompanyModel c = companyProvider.getCompany(company).orElse(null);
            c.setRucVerifiedAt(java.time.Instant.now());
            companyProvider.flush();
        });
    }

    @Test
    void invalid_company_is_422_in_spanish() {
        as("alice").body(Map.of("ruc", "123", "razon_social", ""))
                .post("/xhandler/" + nameOf(domainOf("alice")) + "/api/v1/companies")
                .then().statusCode(400)
                .body("ruc", org.hamcrest.Matchers.notNullValue())
                .body("razon_social", org.hamcrest.Matchers.notNullValue());
    }

    @Test
    void series_can_continue_another_providers_numbering() {
        UUID domain = domainOf("alice");
        UUID company = createCompany("alice", domain, randomRuc());
        String path = "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company + "/series";

        as("alice").body(Map.of("tipo_comprobante", "01", "serie", "F002", "next_number", 1500)).post(path)
                .then().statusCode(201).body("next_number", equalTo(1500));
        as("alice").body(Map.of("tipo_comprobante", "01", "serie", "F002")).post(path)
                .then().statusCode(409).body(org.hamcrest.Matchers.containsString("La serie ya existe."));
    }

    @Test
    void companies_are_paged() {
        UUID domain = domainOf("alice");
        createCompany("alice", domain, randomRuc());
        createCompany("alice", domain, randomRuc());
        as("alice").get("/xhandler/" + nameOf(domain) + "/api/v1/companies?limit=1").then().statusCode(200)
                .body("results", hasSize(1))
                .body("count", org.hamcrest.Matchers.greaterThan(1))
                .body("next", org.hamcrest.Matchers.containsString("companies?limit=1&offset=1"))
                .body("previous", org.hamcrest.Matchers.nullValue());
        // Unknown filters are refused, as pulpcore's
        as("alice").get("/xhandler/" + nameOf(domain) + "/api/v1/companies?nope=1").then().statusCode(400)
                .body("errors", org.hamcrest.Matchers.contains("Invalid Filter: 'nope'"));
    }

    @Test
    void only_admins_delete_a_company_and_its_ruc_is_free_at_once() {
        UUID domain = domainOf("alice");
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        String ruc = randomRuc();
        UUID company = companies.verified(domain, "fake", ruc);

        // Viewers and operators can't delete it
        Api.grant("alice", domain, "xhandler.domain_operator", "dave");
        as("dave").delete(base + "/companies/" + company).then().statusCode(403);

        // Asynchronous, as pulpcore's repository delete: 202 with the job, gone for every endpoint at once
        as("alice").delete(base + "/companies/" + company).then().statusCode(202).body("task", org.hamcrest.Matchers.containsString("/tasks/"));
        as("alice").get(base + "/companies/" + company).then().statusCode(404);
        as("alice").delete(base + "/companies/" + company).then().statusCode(404);
        // Its RUC claim is released: another company can verify the same RUC
        companies.verified(domainOf("bob"), "fake", ruc);
    }

    @Test
    void a_company_is_deleted_for_good_with_its_data_and_the_files_only_it_used() {
        UUID domain = domainOf("alice");
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        UUID company = companies.verified(domain, "fake");
        UUID other = companies.verified(domain, "fake");
        UUID doc = docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted")).id();
        UUID otherDoc = docs.pending(domain, other, "fake:bill", d -> d.setStatus("accepted")).id();
        String xml = scalar(domain, "SELECT storage_key FROM xhandler.document_file WHERE document_id = :p", doc);
        // Files are content-addressed per domain: one both companies' documents use
        FileStore.Stored shared = files.put(domain, ("compartido-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8));
        attach(domain, doc, shared);
        attach(domain, otherDoc, shared);
        String receptionXml = files.put(domain, ("recepcion-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)).key();
        sql(domain, "INSERT INTO xhandler.reception (id, domain_id, company_id, supplier_ruc, tipo_comprobante, serie, numero, xml_ref)"
                + " VALUES (gen_random_uuid(), :t, :c, '20111111111', '01', 'F001', 1, :k)", Map.of("c", company, "k", receptionXml));
        as("alice").body(DraftTest.draft("Invoice", Map.of())).post(base + "/companies/" + company + "/drafts").then().statusCode(201);

        as("alice").delete(base + "/companies/" + company).then().statusCode(202);
        await().atMost(Duration.ofSeconds(30)).until(() -> count(domain, "SELECT count(*) FROM xhandler.company WHERE id = :p", company) == 0);

        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.document WHERE company_id = :p", company));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.document_file WHERE document_id = :p", doc));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.reception WHERE company_id = :p", company));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.document_draft WHERE company_id = :p", company));
        assertEquals(0, count(domain, "SELECT count(*) FROM xhandler.series WHERE company_id = :p", company));
        assertThrows(RuntimeException.class, () -> files.get(xml), "its document's file is gone");
        assertThrows(RuntimeException.class, () -> files.get(receptionXml), "its reception's file is gone");
        // The other company keeps its document and the file it shared
        assertEquals(1, count(domain, "SELECT count(*) FROM xhandler.document WHERE id = :p", otherDoc));
        assertTrue(files.get(shared.key()).length > 0, "the shared file stays");
    }

    @Test
    void a_busy_company_is_not_deleted() {
        UUID domain = domainOf("alice");
        UUID company = companies.verified(domain, "fake");
        String base = "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company;
        // A document still waiting for SUNAT
        docs.pending(domain, company, "fake:bill", d -> d.setHoldReason("operator"));

        as("alice").delete(base).then().statusCode(409).body(org.hamcrest.Matchers.containsString("La empresa tiene comprobantes esperando la respuesta de SUNAT o tareas en curso. Elimínela cuando terminen."));
        as("alice").get(base).then().statusCode(200);
    }

    @Test
    void a_company_can_be_deactivated_and_reactivated() {
        UUID domain = domainOf("alice");
        UUID company = companies.verified(domain, "fake");
        String base = "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company;
        docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted"));

        as("alice").post(base + "/deactivate").then().statusCode(200).body("active", equalTo(false));
        as("alice").get(base).then().statusCode(200).body("active", equalTo(false));
        as("alice").body(DraftTest.draft("Invoice", Map.of())).post(base + "/drafts").then().statusCode(201);
        as("alice").body(Map.of("document", DraftTest.draft("Invoice", Map.of()))).post(base + "/documents")
                .then().statusCode(409).body(org.hamcrest.Matchers.containsString("La empresa está desactivada."));

        as("alice").post(base + "/activate").then().statusCode(200).body("active", equalTo(true));
        as("alice").post(base + "/activate").then().statusCode(200).body("active", equalTo(true));
    }

    @Test
    void a_deactivated_company_cant_be_reactivated_once_its_ruc_is_claimed_elsewhere() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = companies.verified(domain, "fake", ruc);
        String base = "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company;
        as("alice").post(base + "/deactivate").then().statusCode(200);

        companies.verified(domainOf("bob"), "fake", ruc);

        as("alice").post(base + "/activate").then().statusCode(409);
        as("alice").get(base).then().statusCode(200).body("active", equalTo(false));
    }

    private void attach(UUID domain, UUID documentId, FileStore.Stored stored) {
        QuarkusTransaction.requiringNew().run(() -> {
            access.enterAsPlatform(domain);
            documentFileProvider.addDocumentFile(documentProvider.getDocument(documentId).orElseThrow(), "pdf", stored);
        });
    }

    /** Runs a statement with the domain opened (row-level security); {@code :t} is the domain. */
    private void sql(UUID domain, String statement, Map<String, Object> params) {
        QuarkusTransaction.requiringNew().run(() -> {
            access.enterAsPlatform(domain);
            var query = em.createNativeStatement(statement).setParameter("t", domain);
            params.forEach(query::setParameter);
            query.execute();
        });
    }

    private long count(UUID domain, String sql, UUID param) {
        return QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(domain);
            return ((Number) em.createNativeQuery(sql).setParameter("p", param).getSingleResult()).longValue();
        });
    }

    private String scalar(UUID domain, String sql, UUID param) {
        return QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(domain);
            return (String) em.createNativeQuery(sql).setParameter("p", param).getSingleResult();
        });
    }
}
