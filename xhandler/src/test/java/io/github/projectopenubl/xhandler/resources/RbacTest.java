package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomName;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.github.projectopenubl.xhandler.Api.userId;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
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
 * pulpcore's RBAC (DESIGN.md §6): roles assigned globally, on a domain (permissions on the objects
 * inside it) or on one object, checked by access policies; creation hooks; queryset scoping; the
 * superuser. Role assignments are superuser-only (olga). carol is reserved for this class (global
 * assignments, deactivation); every change to her is undone, since the database outlives runs.
 */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class RbacTest {

    @Inject
    UserProvider users;

    private static final String API = "/xhandler/default/api/v1";

    private static String base(UUID domain) {
        return "/xhandler/" + nameOf(domain) + "/api/v1";
    }

    private static String domainHref(UUID domain) {
        return API + "/domains/" + nameOf(domain) + "/";
    }

    private static String roleId(String name) {
        return as("olga").queryParam("name", name).get(API + "/roles").then().statusCode(200)
                .extract().path("results.find { it.name == '" + name + "' }.id");
    }

    private static String assign(String user, Map<String, String> body) {
        return as("olga").body(body).post(API + "/users/" + userId(user) + "/roles").then().statusCode(201).extract().path("xh_href");
    }

    @Test
    void the_creator_owns_the_domain_object_and_strangers_dont_see_it() {
        UUID domain = Api.createDomain("alice", "RBAC");
        // pulp's creation hook: domain_owner on the Domain object
        as("olga").queryParam("content_object", domainHref(domain)).get(API + "/users/" + userId("alice") + "/roles").then().statusCode(200)
                .body("results.role", hasItem("xhandler.domain_owner"));
        // A stranger: the domain isn't listed (scoped by view_domain) and its detail is a 404
        as("bob").get(API + "/domains").then().statusCode(200).body("results.name", not(hasItem(nameOf(domain))));
        as("bob").get(API + "/domains/" + nameOf(domain)).then().statusCode(404);
        // The domain exists: acting inside it without permission is a 403 (pulp's DomainMiddleware 404s only unknown names)
        as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(403);
        as("bob").get(base(domain) + "/companies").then().statusCode(200).body("count", equalTo(0));
    }

    @Test
    void domain_level_roles_grant_on_the_objects_inside_the_domain() {
        UUID domain = Api.createDomain("alice", "RBAC");
        UUID company = Api.createCompany("alice", domain, randomRuc());
        assign("bob", Map.of("role", "xhandler.company_viewer", "domain", domainHref(domain)));
        as("bob").get(base(domain) + "/companies").then().statusCode(200).body("results.id", hasItem(company.toString()));
        as("bob").get(base(domain) + "/companies/" + company).then().statusCode(200);
        as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(403);
        // Domain-level roles never grant permissions about the domain itself
        as("bob").body(Map.of("name", nameOf(domain))).patch(API + "/domains/" + nameOf(domain)).then().statusCode(403);
        // and nothing in another domain
        UUID other = Api.createDomain("alice", "RBAC");
        as("bob").get(base(other) + "/companies").then().statusCode(200).body("count", equalTo(0));
    }

    @Test
    void object_level_roles_grant_on_that_object_only_and_scope_lists() {
        UUID domain = Api.createDomain("alice", "RBAC");
        UUID mine = Api.createCompany("alice", domain, randomRuc());
        UUID another = Api.createCompany("alice", domain, randomRuc());
        assign("bob", Map.of("role", "xhandler.company_owner",
                "content_object", "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + mine + "/"));
        as("bob").get(base(domain) + "/companies").then().statusCode(200)
                .body("count", equalTo(1)).body("results[0].id", equalTo(mine.toString()));
        as("bob").get(base(domain) + "/companies/" + mine).then().statusCode(200);
        as("bob").post(base(domain) + "/companies/" + mine + "/deactivate").then().statusCode(200);
        as("bob").get(base(domain) + "/companies/" + another).then().statusCode(403);
    }

    @Test
    void a_groups_role_grants_access_until_the_user_leaves_the_group() {
        UUID domain = Api.createDomain("alice", "RBAC");
        String group = as("olga").body(Map.of("name", randomName("g"))).post(API + "/groups").then().statusCode(201).extract().path("id");
        try {
            String bob = userId("bob");
            as("olga").body(Map.of("username", "bob")).post(API + "/groups/" + group + "/users").then().statusCode(201);
            as("olga").body(Map.of("role", "xhandler.company_creator", "domain", domainHref(domain)))
                    .post(API + "/groups/" + group + "/roles").then().statusCode(201);
            as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(201);
            as("olga").delete(API + "/groups/" + group + "/users/" + bob).then().statusCode(204);
            as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(403);
        } finally {
            as("olga").delete(API + "/groups/" + group).then().statusCode(204);
        }
    }

    @Test
    void a_global_assignment_grants_every_domain() {
        UUID domain = Api.createDomain("alice", "RBAC");
        UUID company = Api.createCompany("alice", domain, randomRuc());
        String href = assign("carol", Map.of("role", "xhandler.company_viewer"));
        try {
            as("carol").get(base(domain) + "/companies/" + company).then().statusCode(200);
        } finally {
            as("olga").delete(href).then().statusCode(204);
        }
        as("carol").get(base(domain) + "/companies/" + company).then().statusCode(403);
    }

    @Test
    void role_assignments_are_validated_as_pulps() {
        UUID domain = Api.createDomain("alice", "RBAC");
        String carol = API + "/users/" + userId("carol") + "/roles";
        as("olga").body(Map.of("role", "xhandler.domain_viewer", "domain", domainHref(domain), "content_object", domainHref(domain)))
                .post(carol).then().statusCode(400).body("non_field_errors[0]", containsString("excluyentes"));
        // a role on a domain needs a permission on objects that live in domains
        as("olga").body(Map.of("role", "xhandler.domain_viewer", "domain", domainHref(domain))).post(carol)
                .then().statusCode(400).body("non_field_errors[0]", containsString("objetos que vivan en un dominio"));
        // a role on an object needs a permission on that object's model
        as("olga").body(Map.of("role", "xhandler.company_viewer", "content_object", domainHref(domain))).post(carol)
                .then().statusCode(400).body("non_field_errors[0]", containsString("ese tipo de objeto"));
        as("olga").body(Map.of("role", "xhandler.nope")).post(carol).then().statusCode(400).body("role", org.hamcrest.Matchers.notNullValue());
        as("olga").body(Map.of("role", "xhandler.domain_viewer", "content_object", API + "/domains/no-existe/")).post(carol)
                .then().statusCode(400).body("content_object", org.hamcrest.Matchers.notNullValue());
        String href = assign("carol", Map.of("role", "xhandler.domain_viewer", "content_object_prn", "prn:xhandler.domain:" + domain));
        try {
            as("olga").body(Map.of("role", "xhandler.domain_viewer", "content_object", domainHref(domain))).post(carol)
                    .then().statusCode(400).body("non_field_errors[0]", containsString("ya está asignado"));
            as("olga").queryParam("content_object", domainHref(domain)).get(carol).then().statusCode(200)
                    .body("results[0].content_object_prn", equalTo("prn:xhandler.domain:" + domain))
                    .body("results[0].domain", org.hamcrest.Matchers.nullValue());
        } finally {
            as("olga").delete(href).then().statusCode(204);
        }
        // Only the superuser assigns roles, lists users and roles (pulp's viewsets without policy)
        as("alice").body(Map.of("role", "xhandler.company_viewer", "domain", domainHref(domain))).post(carol).then().statusCode(403);
        as("alice").get(API + "/users").then().statusCode(403);
        as("alice").get(API + "/roles").then().statusCode(403);
    }

    @Test
    void locked_roles_cant_change_and_custom_roles_grant_exactly_their_permissions() {
        String owner = roleId("xhandler.domain_owner");
        as("olga").body(Map.of("description", "x")).patch(API + "/roles/" + owner)
                .then().statusCode(403).body(containsString("El rol está bloqueado."));
        as("olga").delete(API + "/roles/" + owner).then().statusCode(403);
        as("olga").queryParam("locked", true).get(API + "/roles").then().statusCode(200)
                .body("results.name", hasItem("xhandler.company_owner"));

        String name = randomName("r");
        String id = as("olga").body(Map.of("name", name, "permissions", List.of("xhandler.view_company")))
                .post(API + "/roles").then().statusCode(201).extract().path("id");
        try {
            UUID domain = Api.createDomain("alice", "RBAC");
            assign("bob", Map.of("role", name, "domain", domainHref(domain)));
            as("bob").get(base(domain) + "/companies").then().statusCode(200);
            as("bob").get(API + "/domains/" + nameOf(domain) + "/my_permissions").then().statusCode(404);
            as("olga").body(Map.of("permissions", List.of("xhandler.view_task"))).patch(API + "/roles/" + id).then().statusCode(200);
            as("bob").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(403);
        } finally {
            as("olga").delete(API + "/roles/" + id).then().statusCode(204);
        }
    }

    @Test
    void the_superuser_may_do_anything_in_any_domain() {
        UUID domain = Api.createDomain("alice", "RBAC");
        as("olga").body(Map.of("ruc", randomRuc(), "razon_social", "X")).post(base(domain) + "/companies").then().statusCode(201);
        as("olga").get(API + "/domains").then().statusCode(200).body("results.name", hasItem(nameOf(domain)));
        as("olga").get(API + "/domains/" + nameOf(domain) + "/my_permissions").then().statusCode(200)
                .body("permissions", hasItem("xhandler.delete_domain"));
    }

    @Test
    void a_dispatched_task_belongs_to_its_dispatcher() {
        UUID domain = Api.createDomain("alice", "RBAC");
        String task = as("alice").body(Map.of("description", "otra")).patch(API + "/domains/" + nameOf(domain))
                .then().statusCode(202).extract().path("task");
        String id = task.replaceAll(".*/tasks/([^/]+)/", "$1");
        as("olga").queryParam("content_object", "prn:xhandler.task:" + id).get(API + "/users/" + userId("alice") + "/roles").then().statusCode(200)
                .body("results.role", containsInAnyOrder("xhandler.task_owner", "xhandler.task_user_dispatcher"));
        as("alice").get(task).then().statusCode(200);
        as("bob").get(task).then().statusCode(404);
    }

    @Test
    void platform_admins_manage_users_and_inactive_users_are_refused() {
        String carol = userId("carol");
        String olga = userId("olga");
        as("olga").get(API + "/me").then().statusCode(200).body("is_platform_admin", equalTo(true));
        as("bob").get(API + "/me").then().statusCode(200).body("is_platform_admin", equalTo(false)).body("username", equalTo("bob"));
        as("olga").queryParam("username", "CARO").get(API + "/users").then().statusCode(200).body("results.id", hasItem(carol));
        as("bob").body(Map.of("is_active", false)).patch(API + "/users/" + carol).then().statusCode(403);
        as("bob").get(API + "/permissions").then().statusCode(200)
                .body("find { it.codename == 'xhandler.view_company' }.content_type", equalTo("company"))
                .body("find { it.codename == 'xhandler.view_domain' }.content_type", equalTo("domain"));
        as("olga").body(Map.of("is_active", false)).patch(API + "/users/" + olga)
                .then().statusCode(409).body(containsString("No puede desactivar su propio usuario."));
        try {
            as("olga").body(Map.of("is_active", false)).patch(API + "/users/" + carol).then().statusCode(200).body("is_active", equalTo(false));
            as("carol").get(API + "/me").then().statusCode(403).body(containsString("Tu usuario está desactivado."));
        } finally {
            as("olga").body(Map.of("is_active", true)).patch(API + "/users/" + carol).then().statusCode(200);
        }
        as("carol").get(API + "/me").then().statusCode(200);
    }

    @Test
    void a_recreated_identity_moves_the_old_row_aside_inactive_and_without_email() {
        String username = randomName("recreated");
        String email = username + "@example.com";
        String oldSubject = UUID.randomUUID().toString();
        UserModel old = QuarkusTransaction.requiringNew().call(() -> users.upsertUser(UUID.randomUUID(),
                new UserProvider.UserClaims("user", oldSubject, username, email, "Re", "Creado")));
        QuarkusTransaction.requiringNew().call(() -> users.upsertUser(UUID.randomUUID(),
                new UserProvider.UserClaims("user", UUID.randomUUID().toString(), username, email, "Re", "Creado")));

        UserModel moved = QuarkusTransaction.requiringNew().call(() -> users.getUserBySubject("user", oldSubject)).orElseThrow();
        assertEquals(old.id(), moved.id());
        assertEquals(username + "~" + old.id().toString().substring(0, 8), moved.username());
        assertFalse(moved.active());
        assertNull(moved.email());
    }
}
