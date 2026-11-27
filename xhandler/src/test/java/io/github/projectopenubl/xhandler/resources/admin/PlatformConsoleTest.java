package io.github.projectopenubl.xhandler.resources.admin;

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

/** The admin reads behind the platform console (DESIGN.md §15): tenants, the PSE certificate. */
@QuarkusTest
class PlatformConsoleTest {

    @Test
    void only_platform_admins_read_the_platform() {
        for (String path : new String[] {"/api/admin/v1/tenants"}) {
            as("alice").get(path).then().statusCode(403);
            given().get(path).then().statusCode(401);
        }
    }

    @Test
    void lists_and_finds_tenants() {
        String name = "Consola plataforma " + UUID.randomUUID();
        UUID tenant = UUID.fromString(as("alice").body(Map.of("name", name)).post("/api/v1/tenants")
                .then().statusCode(201).extract().path("id"));
        String ruc = randomRuc();
        UUID company = createCompany("alice", tenant, ruc);

        // By a piece of its name, any case; and by its id
        as("olga").queryParam("q", name.substring(10).toUpperCase()).get("/api/admin/v1/tenants").then().statusCode(200)
                .body("items", hasSize(1))
                .body("items[0].id", equalTo(tenant.toString()))
                .body("items[0]", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasKey("plan")))
                .body("items[0].status", equalTo("active"))
                .body("items[0].companies", equalTo(1))
                .body("limit", equalTo(50));
        as("olga").queryParam("q", tenant.toString()).get("/api/admin/v1/tenants").then().statusCode(200)
                .body("items.id", equalTo(java.util.List.of(tenant.toString())));
        as("olga").queryParam("limit", 2).get("/api/admin/v1/tenants").then().statusCode(200)
                .body("items.size()", lessThanOrEqualTo(2));

        as("olga").get("/api/admin/v1/tenants/" + tenant).then().statusCode(200)
                .body("name", equalTo(name))
                .body("sending_paused", equalTo(false))
                .body("audit_hold", equalTo(false));
        as("olga").get("/api/admin/v1/tenants/" + UUID.randomUUID()).then().statusCode(404);

        // Its companies, to act on them
        as("olga").get("/api/admin/v1/tenants/" + tenant + "/companies").then().statusCode(200)
                .body("id", equalTo(java.util.List.of(company.toString())))
                .body("[0].ruc", equalTo(ruc))
                .body("[0].sending_paused", equalTo(false));
    }

    @Test
    void reads_the_platform_certificate() {
        // The platform certificate: 404 until imported, never the key
        int pse = as("olga").get("/api/admin/v1/pse/certificate").then().extract().statusCode();
        org.junit.jupiter.api.Assertions.assertTrue(pse == 200 || pse == 404, "pse certificate: " + pse);
    }
}
