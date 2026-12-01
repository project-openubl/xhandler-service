package io.github.projectopenubl.xhandler.resources.admin;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.createCompany;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.projectopenubl.xhandler.Api;
import io.quarkus.test.junit.QuarkusTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The platform console through ordinary endpoints (pulpcore's superuser): every domain in the domain
 * list, any domain's companies, sending holds, and the superuser-only platform resources.
 */
@QuarkusTest
class PlatformConsoleTest {

    @Test
    void only_the_superuser_reads_the_platform_resources() {
        for (String path : new String[] {"/xhandler/default/api/v1/sunat-endpoints", "/xhandler/default/api/v1/pse-platform/certificate",
                "/xhandler/default/api/v1/sire-calendar"}) {
            as("alice").get(path).then().statusCode(403);
            given().get(path).then().statusCode(401);
        }
    }

    @Test
    void the_superuser_sees_every_domain_and_its_companies() {
        String description = "Consola plataforma " + UUID.randomUUID();
        UUID domain = Api.createDomain("alice", description);
        String name = nameOf(domain);
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);

        // A domain olga holds no role on, found by name in the normal domain list
        as("olga").queryParam("name", name).get("/xhandler/default/api/v1/domains").then().statusCode(200)
                .body("count", equalTo(1)).body("results[0].description", equalTo(description))
                .body("results[0]", not(org.hamcrest.Matchers.hasKey("sending_paused")));
        as("olga").get(Api.domainApi(name) + "/companies").then().statusCode(200).body("results.id", hasItem(company.toString()))
                .body("results[0]", not(org.hamcrest.Matchers.hasKey("sending_paused")));
    }

    @Test
    void sending_holds_pause_a_domain_or_a_company() {
        UUID domain = Api.createDomain("alice", "Pausas " + UUID.randomUUID());
        String base = Api.domainApi(nameOf(domain));
        UUID company = createCompany("alice", domain, randomRuc());
        String companyHref = base + "/companies/" + company + "/";

        // Domain members see the holds (sendinghold_viewer on the domain); only holders of
        // add_sendinghold (here the superuser) create them
        as("alice").body(Map.of()).post(base + "/sending-holds").then().statusCode(403);
        String domainHold = as("olga").body(Map.of()).post(base + "/sending-holds").then().statusCode(201)
                .body("company", nullValue()).extract().path("xh_href");
        as("olga").body(Map.of()).post(base + "/sending-holds").then().statusCode(400);
        String companyHold = as("olga").body(Map.of("company", companyHref)).post(base + "/sending-holds").then().statusCode(201)
                .body("company", equalTo(companyHref)).body("prn", org.hamcrest.Matchers.startsWith("prn:xhandler.sendinghold:"))
                .extract().path("xh_href");
        as("olga").body(Map.of("company", base + "/companies/" + UUID.randomUUID() + "/")).post(base + "/sending-holds").then().statusCode(400);

        as("alice").get(base + "/sending-holds").then().statusCode(200).body("count", equalTo(2));
        as("alice").queryParam("company", companyHref).get(base + "/sending-holds").then().statusCode(200).body("count", equalTo(1));
        as("alice").queryParam("company__isnull", "true").get(base + "/sending-holds").then().statusCode(200)
                .body("results[0].xh_href", equalTo(domainHold));
        as("alice").queryParam("q", "company__isnull=true OR company=" + company).get(base + "/sending-holds").then().statusCode(200)
                .body("count", equalTo(2));

        as("alice").delete(companyHold).then().statusCode(403);
        as("olga").delete(companyHold).then().statusCode(204);
        as("olga").delete(domainHold).then().statusCode(204);
        assertTrue(as("alice").get(base + "/sending-holds").then().extract().<Integer>path("count") == 0);
    }

    @Test
    void reads_the_platform_certificate() {
        // The platform certificate: 404 until imported, never the key
        int pse = as("olga").get("/xhandler/default/api/v1/pse-platform/certificate").then().extract().statusCode();
        assertTrue(pse == 200 || pse == 404, "pse certificate: " + pse);
    }
}
