package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.createDomain;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** pulpcore's RolesMixin (list_roles, add_role, remove_role) and the request domain's my_permissions. */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class ObjectRolesTest {

    static final String DOMAINS = "/xhandler/default/api/v1/domains/";

    @Test
    void a_user_with_only_domain_level_roles_reads_their_permissions_in_it() {
        UUID domain = createDomain("alice", "Solo roles en el dominio");
        String name = nameOf(domain);
        Api.assignRoles("carol", domain, List.of("company_viewer"));

        // carol can't list the domain (no view_domain, as in pulpcore) but works inside it
        as("carol").queryParam("name", name).get(DOMAINS).then().statusCode(200).body("count", equalTo(0));
        as("carol").get("/xhandler/" + name + "/api/v1/domains/my_permissions").then().statusCode(200)
                .body("permissions", hasItem("xhandler.view_company"))
                .body("permissions", not(hasItem("xhandler.view_domain")));
        as("carol").get("/xhandler/" + name + "/api/v1/companies").then().statusCode(200);
        // Someone without grants there reads no permission of the domain
        Api.userId("bob");
        as("bob").get("/xhandler/" + name + "/api/v1/domains/my_permissions").then().statusCode(200)
                .body("permissions", not(hasItem("xhandler.view_company")));
    }

    @Test
    void a_domain_owner_manages_the_roles_on_their_domain() {
        UUID domain = createDomain("alice", "Roles sobre el dominio");
        String base = DOMAINS + domain + "/";
        Api.userId("dave");

        as("alice").get(base + "list_roles").then().statusCode(200)
                .body("roles.find { it.role == 'xhandler.domain_owner' }.users", hasItem("alice"));
        Map<String, Object> viewer = Map.of("role", "xhandler.domain_viewer", "users", List.of("dave"));
        as("alice").body(viewer).post(base + "add_role").then().statusCode(201)
                .body("role", equalTo("xhandler.domain_viewer")).body("users", equalTo(List.of("dave")));
        as("alice").body(viewer).post(base + "add_role").then().statusCode(400);
        as("alice").get(base + "list_roles").then().statusCode(200)
                .body("roles.find { it.role == 'xhandler.domain_viewer' }.users", hasItem("dave"));
        as("dave").get(DOMAINS + domain + "/").then().statusCode(200);

        // A role without permissions on domains, an unknown user: field errors
        as("alice").body(Map.of("role", "xhandler.company_viewer", "users", List.of("dave"))).post(base + "add_role")
                .then().statusCode(400).body("role", org.hamcrest.Matchers.notNullValue());
        as("alice").body(Map.of("role", "xhandler.domain_viewer", "users", List.of("nadie-" + UUID.randomUUID())))
                .post(base + "add_role").then().statusCode(400).body("users", org.hamcrest.Matchers.notNullValue());
        // Only who may manage the domain's roles
        as("dave").body(Map.of("role", "xhandler.domain_owner", "users", List.of("dave"))).post(base + "add_role").then().statusCode(403);

        as("alice").body(viewer).post(base + "remove_role").then().statusCode(201);
        as("alice").body(viewer).post(base + "remove_role").then().statusCode(400);
        as("dave").get(DOMAINS + domain + "/").then().statusCode(404);
    }

    @Test
    void groups_take_put_and_their_roles_like_pulps() {
        String group = Api.randomName("grupo");
        String id = as("olga").body(Map.of("name", group)).post("/xhandler/default/api/v1/groups").then().statusCode(201).extract().path("id");
        String renamed = group + "-b";
        as("olga").body(Map.of("name", renamed)).put("/xhandler/default/api/v1/groups/" + id).then().statusCode(200)
                .body("name", equalTo(renamed));
        as("olga").get("/xhandler/default/api/v1/groups/" + id + "/list_roles").then().statusCode(200);
        as("olga").get("/xhandler/default/api/v1/groups/" + id + "/my_permissions").then().statusCode(200);
    }
}
