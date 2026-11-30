package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.nameOf;

import jakarta.inject.Inject;
import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.CompanyModel;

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

    @Test
    void new_company_starts_in_the_sandbox_with_default_series() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);

        as("alice").get("/api/v1/domains/" + nameOf(domain) + "/companies/" + company).then().statusCode(200)
                .body("ruc", equalTo(ruc))
                .body("sunat_env", equalTo("fake"))
                .body("emission_mode", equalTo("software"));
        as("alice").get("/api/v1/domains/" + nameOf(domain) + "/companies/" + company + "/series").then().statusCode(200)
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
                .post("/api/v1/domains/" + nameOf(domainOf("alice")) + "/companies")
                .then().statusCode(422)
                .body("kind", equalTo("invalid_request"))
                .body("message", equalTo("La solicitud tiene datos inválidos."))
                .body("detail", containsString("ruc"));
    }

    @Test
    void series_can_continue_another_providers_numbering() {
        UUID domain = domainOf("alice");
        UUID company = createCompany("alice", domain, randomRuc());
        String path = "/api/v1/domains/" + nameOf(domain) + "/companies/" + company + "/series";

        as("alice").body(Map.of("tipo_comprobante", "01", "serie", "F002", "next_number", 1500)).post(path)
                .then().statusCode(201).body("next_number", equalTo(1500));
        as("alice").body(Map.of("tipo_comprobante", "01", "serie", "F002")).post(path)
                .then().statusCode(409).body("kind", equalTo("series_exists"));
    }

    @Test
    void companies_are_paged() {
        UUID domain = domainOf("alice");
        createCompany("alice", domain, randomRuc());
        createCompany("alice", domain, randomRuc());
        as("alice").get("/api/v1/domains/" + nameOf(domain) + "/companies?limit=1").then().statusCode(200)
                .body("items", hasSize(1))
                .body("limit", equalTo(1))
                .body("offset", equalTo(0));
    }

    @Test
    void a_company_without_documents_is_deleted_with_its_open_drafts() {
        UUID domain = domainOf("alice");
        String base = "/api/v1/domains/" + nameOf(domain);
        UUID company = companies.verified(domain, "fake");
        String draft = as("alice").body(DraftTest.draft("Invoice", Map.of())).post(base + "/companies/" + company + "/drafts")
                .then().statusCode(201).extract().path("id");

        // Viewers and operators can't delete it
        Api.grant("alice", domain, "xhandler.domain_operator", "dave");
        as("dave").delete(base + "/companies/" + company).then().statusCode(403);

        as("alice").delete(base + "/companies/" + company).then().statusCode(204);
        as("alice").get(base + "/companies/" + company).then().statusCode(404);
        as("alice").get(base + "/drafts/" + draft).then().statusCode(404);
        as("alice").delete(base + "/companies/" + company).then().statusCode(404);
        // Its RUC claim is released: another company can verify the same RUC
        String ruc = companyRuc(domain, company);
        companies.verified(domainOf("bob"), "fake", ruc);
    }

    @Test
    void a_company_with_documents_is_kept_and_can_be_deactivated_and_reactivated() {
        UUID domain = domainOf("alice");
        UUID company = companies.verified(domain, "fake");
        String base = "/api/v1/domains/" + nameOf(domain) + "/companies/" + company;
        docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted"));

        as("alice").delete(base).then().statusCode(409).body("kind", equalTo("company_has_documents"));

        as("alice").post(base + "/deactivate").then().statusCode(200).body("active", equalTo(false));
        as("alice").get(base).then().statusCode(200).body("active", equalTo(false));
        as("alice").body(DraftTest.draft("Invoice", Map.of())).post(base + "/drafts").then().statusCode(201);
        as("alice").body(Map.of("document", DraftTest.draft("Invoice", Map.of()))).post(base + "/documents")
                .then().statusCode(409).body("kind", equalTo("company_inactive"));

        as("alice").post(base + "/activate").then().statusCode(200).body("active", equalTo(true));
        as("alice").post(base + "/activate").then().statusCode(200).body("active", equalTo(true));
    }

    @Test
    void a_deactivated_company_cant_be_reactivated_once_its_ruc_is_claimed_elsewhere() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = companies.verified(domain, "fake", ruc);
        String base = "/api/v1/domains/" + nameOf(domain) + "/companies/" + company;
        as("alice").post(base + "/deactivate").then().statusCode(200);

        companies.verified(domainOf("bob"), "fake", ruc);

        as("alice").post(base + "/activate").then().statusCode(409).body("kind", equalTo("ruc_claimed"));
        as("alice").get(base).then().statusCode(200).body("active", equalTo(false));
    }

    private String companyRuc(UUID domain, UUID company) {
        return io.quarkus.narayana.jta.QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(domain);
            return companyProvider.getCompany(company).orElseThrow().getRuc();
        });
    }
}
