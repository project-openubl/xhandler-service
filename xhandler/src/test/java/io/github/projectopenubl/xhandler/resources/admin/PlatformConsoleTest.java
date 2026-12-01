package io.github.projectopenubl.xhandler.resources.admin;

import io.github.projectopenubl.xhandler.Api;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomDomainName;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.createCompany;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

import io.quarkus.test.junit.QuarkusTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The admin reads behind the platform console (DESIGN.md §15): domains, the PSE certificate. */
@QuarkusTest
class PlatformConsoleTest {

    @Test
    void only_platform_admins_read_the_platform() {
        for (String path : new String[] {"/xhandler/api/admin/v1/domains"}) {
            as("alice").get(path).then().statusCode(403);
            given().get(path).then().statusCode(401);
        }
    }

    @Test
    void lists_and_finds_domains() {
        String description = "Consola plataforma " + UUID.randomUUID();
        UUID domain = Api.createDomain("alice", description);
        String name = nameOf(domain);
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);

        // By a piece of its name or description, any case; and by its id
        as("olga").queryParam("q", name.substring(4).toUpperCase()).get("/xhandler/api/admin/v1/domains").then().statusCode(200)
                .body("results.id", equalTo(java.util.List.of(domain.toString())));
        as("olga").queryParam("q", description.substring(10).toUpperCase()).get("/xhandler/api/admin/v1/domains").then().statusCode(200)
                .body("results", hasSize(1))
                .body("results[0].id", equalTo(domain.toString()))
                .body("results[0]", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasKey("plan")))
                .body("results[0].status", equalTo("active"))
                .body("results[0].companies", equalTo(1))
                .body("count", org.hamcrest.Matchers.greaterThan(0));
        as("olga").queryParam("q", domain.toString()).get("/xhandler/api/admin/v1/domains").then().statusCode(200)
                .body("results.id", equalTo(java.util.List.of(domain.toString())));
        as("olga").queryParam("limit", 2).get("/xhandler/api/admin/v1/domains").then().statusCode(200)
                .body("results.size()", lessThanOrEqualTo(2));

        as("olga").get("/xhandler/api/admin/v1/domains/" + nameOf(domain)).then().statusCode(200)
                .body("name", equalTo(name))
                .body("description", equalTo(description))
                .body("sending_paused", equalTo(false))
                .body("$", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasKey("audit_hold")));
        as("olga").get("/xhandler/api/admin/v1/domains/" + randomDomainName()).then().statusCode(404);

        // Its companies, to act on them
        as("olga").get("/xhandler/api/admin/v1/domains/" + nameOf(domain) + "/companies").then().statusCode(200)
                .body("id", equalTo(java.util.List.of(company.toString())))
                .body("[0].ruc", equalTo(ruc))
                .body("[0].sending_paused", equalTo(false));
    }

    @Test
    void reads_the_platform_certificate() {
        // The platform certificate: 404 until imported, never the key
        int pse = as("olga").get("/xhandler/api/admin/v1/pse/certificate").then().extract().statusCode();
        org.junit.jupiter.api.Assertions.assertTrue(pse == 200 || pse == 404, "pse certificate: " + pse);
    }
}
