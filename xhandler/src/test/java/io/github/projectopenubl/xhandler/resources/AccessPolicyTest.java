package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.not;

import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** pulpcore's AccessPolicy API: superuser-only list, retrieve, update (customized) and reset. */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class AccessPolicyTest {

    static final String POLICIES = "/xhandler/default/api/v1/access_policies/";

    @Test
    void the_superuser_customizes_a_policy_and_resets_it() {
        as("olga").get(POLICIES).then().statusCode(200).body("count", greaterThan(10));
        as("alice").get(POLICIES).then().statusCode(403);
        String href = as("olga").queryParam("viewset_name", "exchange-rates").get(POLICIES).then().statusCode(200)
                .body("count", equalTo(1)).body("results[0].customized", equalTo(false))
                .extract().path("results[0].xh_href");
        String rates = "/xhandler/default/api/v1/exchange-rates";
        as("alice").get(rates).then().statusCode(not(equalTo(403)));

        // Only the superuser now: drf-access-policy's grammar, a principal as one string
        as("olga").body(Map.of("statements", List.of(Map.of("action", "*", "principal", "admin", "effect", "allow"))))
                .patch(href).then().statusCode(200).body("customized", equalTo(true));
        as("alice").get(rates).then().statusCode(403);
        as("olga").queryParam("customized", "true").queryParam("viewset_name", "exchange-rates").get(POLICIES).then()
                .body("count", equalTo(1));

        // Statements pulp wouldn't evaluate are refused
        as("olga").body(Map.of("statements", List.of(Map.of("action", "*", "principal", "nobody", "effect", "allow"))))
                .patch(href).then().statusCode(400).body("statements", org.hamcrest.Matchers.notNullValue());
        as("olga").body(Map.of("statements", List.of(Map.of("action", "*", "principal", "*", "effect", "allow",
                "condition", "has_model_perms:xhandler.nope")))).patch(href).then().statusCode(400);

        as("olga").post(href + "reset").then().statusCode(200).body("customized", equalTo(false));
        as("alice").get(rates).then().statusCode(not(equalTo(403)));
    }

    @Test
    void a_group_principal_matches_its_members() {
        String href = as("olga").queryParam("viewset_name", "permissions").get(POLICIES).then().statusCode(200)
                .extract().path("results[0].xh_href");
        String group = io.github.projectopenubl.xhandler.Api.randomName("politica");
        String id = as("olga").body(Map.of("name", group)).post("/xhandler/default/api/v1/groups").then().statusCode(201).extract().path("id");
        io.github.projectopenubl.xhandler.Api.userId("carol");
        as("olga").body(Map.of("username", "carol")).post("/xhandler/default/api/v1/groups/" + id + "/users").then().statusCode(201);
        try {
            as("olga").body(Map.of("statements", List.of(Map.of("action", List.of("*"), "principal", List.of("group:" + group),
                    "effect", "allow")))).put(href).then().statusCode(200);
            as("carol").get("/xhandler/default/api/v1/permissions").then().statusCode(200);
            as("dave").get("/xhandler/default/api/v1/permissions").then().statusCode(403);
        } finally {
            as("olga").post(href + "reset").then().statusCode(200);
        }
    }
}
