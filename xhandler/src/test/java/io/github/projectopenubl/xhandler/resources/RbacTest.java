package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomName;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.github.projectopenubl.xhandler.Api.userId;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.models.UserProvider;
import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pulp-style RBAC (DESIGN.md §6): roles assigned to users and groups, on one domain or globally.
 * carol is reserved for this class (global assignments, deactivation); every change to her is
 * undone in a finally block, since the database outlives test runs.
 */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class RbacTest {

    @Inject
    UserProvider users;

    private static UUID newDomain() {
        return Api.createDomain("alice", "RBAC");
    }

    private static String base(UUID domain) {
        return "/xhandler/" + nameOf(domain) + "/api/v1";
    }

    private static String roleId(String name) {
        return as("olga").queryParam("name", name).get("/xhandler/default/api/v1/roles").then().statusCode(200)
                .extract().path("results.find { it.name == '" + name + "' }.id");
    }

    @Test
    void the_creator_owns_the_domain_and_strangers_get_404() {
        UUID domain = newDomain();
        as("alice").get(Api.self(base(domain)) + "/roles").then().statusCode(200)
                .body("find { it.role == 'xhandler.domain_owner' }.users.username", contains("alice"));
        as("alice").get(Api.self(base(domain)) + "/my_permissions").then().statusCode(200)
                .body("permissions", hasItem("xhandler.delete_domain"));
        userId("bob");
        as("bob").get(Api.self(base(domain))).then().statusCode(404);
        as("bob").get(base(domain) + "/companies").then().statusCode(404);
        as("bob").get(Api.self(base(domain)) + "/my_permissions").then().statusCode(404);
    }

    @Test
    void viewers_read_operators_operate_admins_administer() {
        UUID domain = newDomain();
        Api.grant("alice", domain, "xhandler.domain_viewer", "bob");
        as("bob").get(base(domain) + "/companies").then().statusCode(200);
        as("bob").get(base(domain) + "/tasks").then().statusCode(200);
        as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies")
                .then().statusCode(403).body(org.hamcrest.Matchers.containsString("No tiene permiso para realizar esta acción."));
        as("bob").get(Api.self(base(domain)) + "/roles").then().statusCode(403);

        as("alice").body(Map.of("role", "xhandler.domain_operator", "users", List.of("bob"))).post(Api.self(base(domain)) + "/roles/add")
                .then().statusCode(200);
        as("bob").get(Api.self(base(domain)) + "/my_permissions").then().statusCode(200)
                .body("permissions", hasItem("xhandler.emit_document")).body("permissions", not(hasItem("xhandler.add_company")));
        as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(403);

        as("alice").body(Map.of("role", "xhandler.domain_admin", "users", List.of("bob"))).post(Api.self(base(domain)) + "/roles/add")
                .then().statusCode(200);
        as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(201);
        // Admins don't leave the domain: that's the owner's
        as("bob").get(Api.self(base(domain))).then().statusCode(200).body("permissions", not(hasItem("xhandler.delete_domain")));
    }

    @Test
    void a_groups_role_grants_access_until_the_user_leaves_the_group() {
        UUID domain = newDomain();
        String carol = userId("carol");
        String group = randomName("g");
        String groupId = as("olga").body(Map.of("name", group)).post("/xhandler/default/api/v1/groups").then().statusCode(201).extract().path("id");
        try {
            as("olga").body(Map.of("name", group)).post("/xhandler/default/api/v1/groups").then().statusCode(400).body("name", org.hamcrest.Matchers.notNullValue());
            as("olga").body(Map.of("username", "carol")).post("/xhandler/default/api/v1/groups/" + groupId + "/users").then().statusCode(201);
            as("alice").body(Map.of("role", "xhandler.domain_viewer", "groups", List.of(group))).post(Api.self(base(domain)) + "/roles/add")
                    .then().statusCode(200).body("groups.name", contains(group));

            as("carol").get(Api.self(base(domain))).then().statusCode(200).body("permissions", hasItem("xhandler.view_company"));
            as("olga").get("/xhandler/default/api/v1/users/" + carol).then().statusCode(200).body("groups.name", hasItem(group))
                    .body("role_count", notNullValue());
            as("olga").get("/xhandler/default/api/v1/groups/" + groupId).then().statusCode(200).body("user_count", equalTo(1)).body("role_count", equalTo(1));
            as("olga").queryParam("name", group).get("/xhandler/default/api/v1/groups").then().statusCode(200)
                    .body("results[0].user_count", nullValue()).body("results[0].role_count", nullValue());
            as("olga").queryParam("username", "carol").get("/xhandler/default/api/v1/users").then().statusCode(200).body("results[0].role_count", nullValue());

            as("olga").delete("/xhandler/default/api/v1/groups/" + groupId + "/users/" + carol).then().statusCode(204);
            as("carol").get(Api.self(base(domain))).then().statusCode(404);
        } finally {
            as("olga").delete("/xhandler/default/api/v1/groups/" + groupId).then().statusCode(204);
        }
    }

    @Test
    void a_global_assignment_grants_every_domain() {
        String carol = userId("carol");
        UUID domain = newDomain();
        as("carol").get(Api.self(base(domain))).then().statusCode(404);
        // Only the platform administrator (or manage_roles_user) assigns globally
        as("alice").body(Map.of("role", "xhandler.domain_viewer")).post("/xhandler/default/api/v1/users/" + carol + "/roles").then().statusCode(403);
        String assignment = as("olga").body(Map.of("role", "xhandler.domain_viewer")).post("/xhandler/default/api/v1/users/" + carol + "/roles")
                .then().statusCode(201).body("domain", equalTo(null)).extract().path("id");
        try {
            as("carol").get(Api.self(base(domain))).then().statusCode(200);
            as("carol").get(base(newDomain()) + "/companies").then().statusCode(200);
            as("carol").queryParam("name", nameOf(domain)).get("/xhandler/default/api/v1/domains").then().statusCode(200)
                    .body("results.id", hasItem(domain.toString()));
            as("olga").queryParam("domain", "").get("/xhandler/default/api/v1/users/" + carol + "/roles").then().statusCode(200)
                    .body("results.id", hasItem(assignment));
        } finally {
            as("olga").delete("/xhandler/default/api/v1/users/" + carol + "/roles/" + assignment).then().statusCode(204);
        }
        as("carol").get(Api.self(base(domain))).then().statusCode(404);
    }

    @Test
    void locked_roles_cant_change_and_custom_roles_grant_exactly_their_permissions() {
        String owner = roleId("xhandler.domain_owner");
        as("olga").body(Map.of("description", "x")).patch("/xhandler/default/api/v1/roles/" + owner)
                .then().statusCode(403).body(org.hamcrest.Matchers.containsString("El rol está bloqueado."));
        as("olga").delete("/xhandler/default/api/v1/roles/" + owner).then().statusCode(403).body(org.hamcrest.Matchers.containsString("El rol está bloqueado."));
        as("olga").queryParam("locked", true).get("/xhandler/default/api/v1/roles").then().statusCode(200)
                .body("results.name", hasItem("xhandler.iam_admin"));

        as("olga").body(Map.of("name", randomName("r"), "permissions", List.of("xhandler.view_domain", "xhandler.fly")))
                .post("/xhandler/default/api/v1/roles").then().statusCode(400).body(org.hamcrest.Matchers.containsString("Permiso desconocido:"));
        as("olga").body(Map.of("name", "xhandler.mine", "permissions", List.of())).post("/xhandler/default/api/v1/roles").then().statusCode(400);
        as("bob").body(Map.of("name", randomName("r"), "permissions", List.of())).post("/xhandler/default/api/v1/roles").then().statusCode(403);

        String name = randomName("r");
        String id = as("olga").body(Map.of("name", name, "permissions", List.of("xhandler.view_domain", "xhandler.view_company")))
                .post("/xhandler/default/api/v1/roles").then().statusCode(201).body("locked", equalTo(false)).extract().path("id");
        try {
            as("olga").body(Map.of("name", name, "permissions", List.of())).post("/xhandler/default/api/v1/roles")
                    .then().statusCode(400).body("name", org.hamcrest.Matchers.notNullValue());
            UUID domain = newDomain();
            Api.grant("alice", domain, name, "bob");
            as("bob").get(Api.self(base(domain)) + "/my_permissions").then().statusCode(200)
                    .body("permissions", containsInAnyOrder("xhandler.view_domain", "xhandler.view_company"));
            as("bob").get(base(domain) + "/companies").then().statusCode(200);
            as("bob").get(base(domain) + "/tasks").then().statusCode(403);

            // Changing the role changes what its holders can do
            as("olga").body(Map.of("permissions", List.of("xhandler.view_domain", "xhandler.view_task"))).patch("/xhandler/default/api/v1/roles/" + id)
                    .then().statusCode(200);
            as("bob").get(base(domain) + "/tasks").then().statusCode(200);
            as("bob").get(base(domain) + "/companies").then().statusCode(403);
        } finally {
            as("olga").delete("/xhandler/default/api/v1/roles/" + id).then().statusCode(204);
        }
    }

    @Test
    void no_escalation_and_the_last_owner_stays() {
        UUID domain = newDomain();
        Api.grant("alice", domain, "xhandler.domain_admin", "bob");
        String bob = userId("bob");
        String alice = userId("alice");
        // An admin can't give the owner role, through either endpoint
        as("bob").body(Map.of("role", "xhandler.domain_owner", "domain", nameOf(domain))).post("/xhandler/default/api/v1/users/" + bob + "/roles")
                .then().statusCode(403).body(org.hamcrest.Matchers.containsString("No puede asignar ni quitar un rol con permisos que usted no tiene"));
        // An admin of a domain assigns there, not elsewhere
        as("bob").body(Map.of("role", "xhandler.domain_viewer", "domain", nameOf(newDomain()))).post("/xhandler/default/api/v1/users/" + bob + "/roles")
                .then().statusCode(404);

        String ownerAssignment = as("olga").queryParam("domain", nameOf(domain)).get("/xhandler/default/api/v1/users/" + alice + "/roles")
                .then().statusCode(200).extract().path("results.find { it.role == 'xhandler.domain_owner' }.id");
        as("alice").delete("/xhandler/default/api/v1/users/" + alice + "/roles/" + ownerAssignment)
                .then().statusCode(409).body(org.hamcrest.Matchers.containsString("El dominio debe conservar al menos un propietario."));
    }

    @Test
    void platform_admins_manage_users_and_inactive_users_are_refused() {
        String carol = userId("carol");
        String olga = userId("olga");
        as("olga").get("/xhandler/default/api/v1/me").then().statusCode(200).body("is_platform_admin", equalTo(true));
        as("bob").get("/xhandler/default/api/v1/me").then().statusCode(200).body("is_platform_admin", equalTo(false)).body("username", equalTo("bob"));
        as("olga").queryParam("username", "CARO").get("/xhandler/default/api/v1/users").then().statusCode(200).body("results.id", hasItem(carol));
        as("bob").get("/xhandler/default/api/v1/users").then().statusCode(403);
        as("bob").body(Map.of("is_active", false)).patch("/xhandler/default/api/v1/users/" + carol).then().statusCode(403);
        as("bob").get("/xhandler/default/api/v1/permissions").then().statusCode(200)
                .body("find { it.codename == 'xhandler.view_user' }.scope", equalTo("global"))
                .body("find { it.codename == 'xhandler.emit_document' }.scope", equalTo("domain"));
        as("olga").body(Map.of("is_active", false)).patch("/xhandler/default/api/v1/users/" + olga)
                .then().statusCode(409).body(org.hamcrest.Matchers.containsString("No puede desactivar su propio usuario."));

        try {
            as("olga").body(Map.of("is_active", false)).patch("/xhandler/default/api/v1/users/" + carol).then().statusCode(200).body("is_active", equalTo(false));
            as("carol").get("/xhandler/default/api/v1/me").then().statusCode(403).body(org.hamcrest.Matchers.containsString("Tu usuario está desactivado."));
            as("olga").queryParam("is_active", false).get("/xhandler/default/api/v1/users").then().statusCode(200).body("results.id", hasItem(carol));
        } finally {
            as("olga").body(Map.of("is_active", true)).patch("/xhandler/default/api/v1/users/" + carol).then().statusCode(200);
        }
        as("carol").get("/xhandler/default/api/v1/me").then().statusCode(200);
    }

    @Test
    void principals_are_found_by_exact_match_only() {
        UUID domain = newDomain();
        userId("carol");
        String principals = Api.self(base(domain)) + "/principals";
        as("alice").queryParam("q", "carol").get(principals).then().statusCode(200).body("users.username", contains("carol"));
        as("alice").queryParam("q", "carol@example.com").get(principals).then().statusCode(200).body("users.username", contains("carol"));
        as("alice").queryParam("q", "caro").get(principals).then().statusCode(200).body("users", empty()).body("groups", empty());
        Api.grant("alice", domain, "xhandler.domain_viewer", "bob");
        as("bob").queryParam("q", "carol").get(principals).then().statusCode(403);
    }

    @Test
    void a_recreated_identity_moves_the_old_row_aside_inactive_and_without_email() {
        UUID domain = newDomain();
        String username = randomName("recreated");
        String email = username + "@example.com";
        String oldSubject = UUID.randomUUID().toString();
        UserModel old = QuarkusTransaction.requiringNew().call(() -> users.upsertUser(UUID.randomUUID(),
                new UserProvider.UserClaims("user", oldSubject, username, email, "Re", "Creado")));
        UserModel recreated = QuarkusTransaction.requiringNew().call(() -> users.upsertUser(UUID.randomUUID(),
                new UserProvider.UserClaims("user", UUID.randomUUID().toString(), username, email, "Re", "Creado")));

        UserModel moved = QuarkusTransaction.requiringNew().call(() -> users.getUserBySubject("user", oldSubject)).orElseThrow();
        assertEquals(old.id(), moved.id());
        assertEquals(username + "~" + old.id().toString().substring(0, 8), moved.username());
        assertFalse(moved.active());
        assertNull(moved.email());

        as("alice").queryParam("q", email).get(Api.self(base(domain)) + "/principals").then().statusCode(200)
                .body("users.id", contains(recreated.id().toString()));
        as("alice").queryParam("q", moved.username()).get(Api.self(base(domain)) + "/principals").then().statusCode(200).body("users", empty());
    }
}
