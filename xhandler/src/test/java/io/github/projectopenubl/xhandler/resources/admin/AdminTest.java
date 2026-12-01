package io.github.projectopenubl.xhandler.resources.admin;

import io.github.projectopenubl.xhandler.Api;
import static io.github.projectopenubl.xhandler.Api.nameOf;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.domainOf;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;

import io.github.projectopenubl.xhandler.resources.TestCompanies;
import io.github.projectopenubl.xhandler.resources.TestDocuments;
import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class AdminTest {

    @Inject
    TestDocuments docs;

    @Inject
    TestCompanies companies;

    @Test
    void status_is_public_and_reports_workers_and_versions() {
        given().get("/xhandler/api/v1/status").then().statusCode(200)
                .body("database", equalTo(true))
                .body("engine", equalTo(true))
                .body("versions.engine", equalTo("0.0.0-stub"))
                .body("workers.find { it.role == 'all' }.online", greaterThanOrEqualTo(1));
    }

    @Test
    void only_the_superuser_reaches_the_platform_endpoints() {
        // No access policy: pulpcore's fallback, the superuser only
        as("alice").get("/xhandler/default/api/v1/sunat-endpoints").then().statusCode(403);
        given().get("/xhandler/default/api/v1/sunat-endpoints").then().statusCode(401);
        as("alice").get("/xhandler/default/api/v1/migrations").then().statusCode(403);
        as("olga").get("/xhandler/default/api/v1/migrations").then().statusCode(200)
                .body("version", hasItem("1"))
                .body("find { it.version == '1' }.state", equalTo("Success"));
    }

    @Test
    void the_superuser_holds_releases_and_retries_any_domains_documents() {
        UUID domain = domainOf("alice");
        UUID company = companies.verified(domain, "fake");
        TestDocuments.Created doc = docs.pending(domain, company, "t-" + UUID.randomUUID() + ":invoice",
                d -> d.setNextAttemptAt(java.time.Instant.now().plusSeconds(3600)));

        as("olga").post(Api.domainApi(nameOf(domain)) + "/documents/" + doc.id() + "/hold").then().statusCode(200)
                .body("hold_reason", equalTo("operator"));
        // Retrying a held document clears the hold and attempts now
        as("olga").post(Api.domainApi(nameOf(domain)) + "/documents/" + doc.id() + "/retry").then().statusCode(200)
                .body("hold_reason", org.hamcrest.Matchers.nullValue())
                .body("next_attempt_at", notNullValue());
        await().atMost(Duration.ofSeconds(20)).until(() -> "accepted".equals(docs.get(domain, doc.id()).getStatus()));

        // A definitive document can't be retried
        as("olga").post(Api.domainApi(nameOf(domain)) + "/documents/" + doc.id() + "/retry").then().statusCode(409);
        as("olga").post(Api.domainApi(nameOf(domain)) + "/documents/" + UUID.randomUUID() + "/retry").then().statusCode(404);
    }

    @Test
    void releasing_a_held_document_makes_it_due() {
        UUID domain = domainOf("alice");
        UUID company = companies.verified(domain, "fake");
        TestDocuments.Created doc = docs.pending(domain, company, "t-" + UUID.randomUUID() + ":invoice", d -> {
            d.setHoldReason("operator");
            d.setNextAttemptAt(java.time.Instant.now().plusSeconds(3600));
        });
        as("olga").post(Api.domainApi(nameOf(domain)) + "/documents/" + doc.id() + "/release").then().statusCode(200)
                .body("hold_reason", org.hamcrest.Matchers.nullValue());
        await().atMost(Duration.ofSeconds(20)).until(() -> "accepted".equals(docs.get(domain, doc.id()).getStatus()));
    }

    @Test
    void endpoints_can_be_held_and_capped() {
        UUID domain = domainOf("alice");
        UUID company = companies.verified(domain, "fake");
        String endpoint = "t-" + UUID.randomUUID() + ":invoice";
        docs.pending(domain, company, endpoint, d -> d.setNextAttemptAt(java.time.Instant.now().plusSeconds(3600)));
        // The reconciler registers endpoints it sees in the backlog
        await().atMost(Duration.ofSeconds(10)).until(() -> as("olga").get("/xhandler/default/api/v1/sunat-endpoints").then().extract()
                .jsonPath().getList("id").contains(endpoint));

        as("olga").body(Map.of("concurrency_cap", 3)).patch("/xhandler/default/api/v1/sunat-endpoints/" + endpoint).then().statusCode(200)
                .body("concurrency_cap", equalTo(3));
        as("olga").post("/xhandler/default/api/v1/sunat-endpoints/" + endpoint + "/hold").then().statusCode(200).body("paused", equalTo(true));
        as("olga").post("/xhandler/default/api/v1/sunat-endpoints/" + endpoint + "/release").then().statusCode(200).body("paused", equalTo(false));
        as("olga").post("/xhandler/default/api/v1/repair/requeue-stuck").then().statusCode(200).body("count", greaterThanOrEqualTo(0));
    }
}
