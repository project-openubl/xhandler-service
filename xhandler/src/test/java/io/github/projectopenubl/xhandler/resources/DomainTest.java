package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomDomainName;

import jakarta.inject.Inject;
import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.security.LockedRole;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.DomainAccess;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.asAcmeErp;
import static io.github.projectopenubl.xhandler.Api.createCompany;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.github.projectopenubl.xhandler.Api.createDomain;
import static io.github.projectopenubl.xhandler.Api.domainOf;
import static io.github.projectopenubl.xhandler.Api.named;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.projectopenubl.xhandler.models.CompanyModel;
import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class DomainTest {

    @Inject
    CompanyProvider companyProvider;

    @Test
    void anonymous_requests_are_rejected() {
        given().get("/xhandler/default/api/v1/domains").then().statusCode(401);
    }

    @Test
    void creating_a_domain_needs_add_domain_and_makes_the_creator_its_owner() {
        // As pulpcore's core.add_domain: without the domain creator role it's 403
        as("carol").body(Map.of("name", randomDomainName())).post("/xhandler/default/api/v1/domains").then().statusCode(403);

        UUID domain = domainOf("alice");
        as("alice").queryParam("name", nameOf(domain)).get("/xhandler/default/api/v1/domains").then().statusCode(200)
                .body("results.id", hasItem(domain.toString()));

        String name = randomDomainName();
        String another = as("alice").body(Map.of("name", name, "description", "  Otra SAC  ", "labels", Map.of("env", "prod")))
                .post("/xhandler/default/api/v1/domains")
                .then().statusCode(201)
                .body("name", equalTo(name))
                .body("description", equalTo("Otra SAC"))
                .body("labels.env", equalTo("prod"))
                .body("href", equalTo("/xhandler/default/api/v1/domains/" + name + "/"))
                .body("created_at", org.hamcrest.Matchers.notNullValue())
                .extract().path("id");
        as("alice").get("/xhandler/default/api/v1/domains/" + name).then().statusCode(200)
                .body("id", equalTo(another))
                .body("prn", equalTo("prn:xhandler.domain:" + another));
        // pulp's creation hook: domain_owner on the Domain object
        as("alice").get("/xhandler/default/api/v1/domains/" + name + "/my_permissions").then().statusCode(200)
                .body("permissions", hasItem("xhandler.delete_domain"));
    }

    @Test
    void the_list_is_paged_and_filtered_as_pulpcore() {
        String prefix = "lst" + UUID.randomUUID().toString().substring(0, 8);
        Api.canCreateDomains("alice");
        for (String suffix : new String[] {"-b", "-a", "-C"}) {
            as("alice").body(Map.of("name", prefix + suffix, "labels", Map.of("tier", suffix.equals("-a") ? "gold" : "silver", "k", "x")))
                    .post("/xhandler/default/api/v1/domains").then().statusCode(201);
        }
        as("alice").queryParam("name__contains", prefix).get("/xhandler/default/api/v1/domains").then().statusCode(200)
                .body("results.name", org.hamcrest.Matchers.contains(prefix + "-C", prefix + "-a", prefix + "-b"))
                .body("count", equalTo(3)).body("next", org.hamcrest.Matchers.nullValue()).body("previous", org.hamcrest.Matchers.nullValue());
        as("alice").queryParam("name__icontains", prefix.toUpperCase()).queryParam("ordering", "-name").queryParam("limit", 2)
                .get("/xhandler/default/api/v1/domains").then().statusCode(200)
                .body("results.name", org.hamcrest.Matchers.contains(prefix + "-b", prefix + "-a"));
        as("alice").queryParam("name__in", prefix + "-a," + prefix + "-C").get("/xhandler/default/api/v1/domains").then().statusCode(200)
                .body("results", hasSize(2));
        as("alice").queryParam("name", prefix + "-a").get("/xhandler/default/api/v1/domains").then().statusCode(200).body("results", hasSize(1));
        // pulpcore's pulp_label_select
        as("alice").queryParam("name__contains", prefix).queryParam("pulp_label_select", "tier=gold").get("/xhandler/default/api/v1/domains")
                .then().statusCode(200).body("results.name", org.hamcrest.Matchers.contains(prefix + "-a"));
        as("alice").queryParam("name__contains", prefix).queryParam("pulp_label_select", "tier!=gold,k").get("/xhandler/default/api/v1/domains")
                .then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("name__contains", prefix).queryParam("pulp_label_select", "tier~SIL").get("/xhandler/default/api/v1/domains")
                .then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("name__contains", prefix).queryParam("pulp_label_select", "!tier").get("/xhandler/default/api/v1/domains")
                .then().statusCode(200).body("results", hasSize(0));
        as("alice").queryParam("pulp_label_select", "!tier=gold").get("/xhandler/default/api/v1/domains").then().statusCode(400);
        as("alice").queryParam("ordering", "plan").get("/xhandler/default/api/v1/domains").then().statusCode(400);
    }

    @Test
    void labels_are_set_and_unset_one_by_one() {
        UUID domain = createDomain("alice", "Etiquetas SAC");
        String base = "/xhandler/" + nameOf(domain) + "/api/v1";
        as("alice").body(Map.of("key", "equipo", "value", "ventas")).post(Api.self(base) + "/set_label").then().statusCode(201)
                .body("key", equalTo("equipo")).body("value", equalTo("ventas"));
        as("alice").get(Api.self(base)).then().body("labels.equipo", equalTo("ventas"));
        as("alice").body(Map.of("key", "mal(clave)", "value", "x")).post(Api.self(base) + "/set_label").then().statusCode(400);
        as("alice").body(Map.of("key", "ok", "value", "con (paréntesis)")).post(Api.self(base) + "/set_label").then().statusCode(400);
        as("alice").body(Map.of("key", "equipo")).post(Api.self(base) + "/unset_label").then().statusCode(201)
                .body("key", equalTo("equipo")).body("value", equalTo("ventas"));
        as("alice").body(Map.of("key", "equipo")).post(Api.self(base) + "/unset_label").then().statusCode(400);
        as("alice").get(Api.self(base)).then().body("labels", org.hamcrest.Matchers.anEmptyMap());
    }

    @Test
    void every_domain_has_its_status() {
        UUID domain = domainOf("alice");
        as("alice").get("/xhandler/" + nameOf(domain) + "/api/v1/status").then().statusCode(200)
                .body("database", equalTo(true)).body("domain_enabled", equalTo(true));
        // pulp's per-domain status is open to every caller
        as("bob").get("/xhandler/" + nameOf(domain) + "/api/v1/status").then().statusCode(200);
    }

    @Test
    void names_are_slugs_of_at_most_50_characters() {
        Api.canCreateDomains("alice");
        for (String invalid : new String[] {"", "con espacio", "acentuación", "punto.final", "barra/x", "a".repeat(51)}) {
            as("alice").body(Map.of("name", invalid)).post("/xhandler/default/api/v1/domains")
                    .then().statusCode(400);
        }
        // Reserved as in pulpcore, any case
        for (String reserved : new String[] {"api", "Content"}) {
            as("alice").body(Map.of("name", reserved)).post("/xhandler/default/api/v1/domains").then().statusCode(400);
        }
        // Letters of any case, digits, hyphens and underscores; exactly 50 is fine
        String name = ("Ok_" + UUID.randomUUID()).substring(0, 39) + "-" + "x".repeat(10);
        assertEquals(50, name.length());
        as("alice").body(Map.of("name", name)).post("/xhandler/default/api/v1/domains").then().statusCode(201).body("name", equalTo(name));
    }

    @Test
    void names_are_unique() {
        Api.canCreateDomains("alice");
        Api.canCreateDomains("bob");
        String name = randomDomainName();
        as("alice").body(Map.of("name", name)).post("/xhandler/default/api/v1/domains").then().statusCode(201);
        as("bob").body(Map.of("name", name)).post("/xhandler/default/api/v1/domains")
                .then().statusCode(400).body("name", org.hamcrest.Matchers.notNullValue()).body("name", org.hamcrest.Matchers.contains("Ya existe un dominio con ese nombre."));
        // Case-sensitive, as in pulpcore
        as("bob").body(Map.of("name", name.toUpperCase())).post("/xhandler/default/api/v1/domains").then().statusCode(201);
    }

    @Test
    void renaming_moves_the_domain_to_its_new_path_once_its_job_runs() {
        UUID domain = createDomain("alice", "Antes SAC");
        String before = nameOf(domain);
        String after = randomDomainName();

        // Asynchronous, as pulpcore's AsyncUpdateMixin: 202 with the job
        String job = as("alice").body(Map.of("name", after, "description", "Después SAC")).put("/xhandler/default/api/v1/domains/" + before)
                .then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", job));
        named(domain, after);
        as("alice").get("/xhandler/default/api/v1/domains/" + after).then().statusCode(200)
                .body("id", equalTo(domain.toString())).body("description", equalTo("Después SAC"))
                .body("labels", org.hamcrest.Matchers.anEmptyMap());

        // The old name stops resolving; the new one works for every resource
        as("alice").get("/xhandler/default/api/v1/domains/" + before).then().statusCode(404);
        as("alice").get("/xhandler/" + before + "/api/v1/companies").then().statusCode(404);
        as("alice").get("/xhandler/" + after + "/api/v1/companies").then().statusCode(200);
        // The old name is free again
        Api.canCreateDomains("bob");
        as("bob").body(Map.of("name", before)).post("/xhandler/default/api/v1/domains").then().statusCode(201);

        // PATCH changes only what it carries
        String patched = as("alice").body(Map.of("labels", Map.of("a", "b"))).patch("/xhandler/default/api/v1/domains/" + after)
                .then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", patched));
        as("alice").get("/xhandler/default/api/v1/domains/" + after).then().body("description", equalTo("Después SAC")).body("labels.a", equalTo("b"));

        // Taken, reserved and invalid names and bad labels are refused at once
        String taken = nameOf(createDomain("alice", "Otra"));
        as("alice").body(Map.of("name", taken)).put("/xhandler/default/api/v1/domains/" + after).then().statusCode(400).body("name", org.hamcrest.Matchers.notNullValue());
        as("alice").body(Map.of("name", "no válido")).put("/xhandler/default/api/v1/domains/" + after).then().statusCode(400)
                ;
        as("alice").body(Map.of("name", "api")).patch("/xhandler/default/api/v1/domains/" + after).then().statusCode(400);
        as("alice").body(Map.of("labels", Map.of("x", "(y)"))).patch("/xhandler/default/api/v1/domains/" + after).then().statusCode(400);
        // Strangers can't rename it (pulp: 403 on a known domain)
        as("bob").body(Map.of("name", randomDomainName())).put("/xhandler/default/api/v1/domains/" + after).then().statusCode(403);
    }

    @Test
    void domains_are_invisible_to_other_people() {
        UUID alices = domainOf("alice");
        createCompany("alice", alices, randomRuc());
        domainOf("bob");

        as("bob").queryParam("name", nameOf(alices)).get("/xhandler/default/api/v1/domains").then().statusCode(200).body("results", hasSize(0));
        // Unknown and foreign domains look the same: 404, nothing leaks
        as("bob").get("/xhandler/default/api/v1/domains/" + nameOf(alices)).then().statusCode(404).body(org.hamcrest.Matchers.containsString("No encontrado."));
        // pulp's list: allowed, scoped to what the caller may view
        as("bob").get("/xhandler/" + nameOf(alices) + "/api/v1/companies").then().statusCode(200).body("count", equalTo(0));
        as("bob").get("/xhandler/" + randomDomainName() + "/api/v1/companies").then().statusCode(404);
    }

    @Test
    void queries_without_an_open_domain_see_no_rows() {
        UUID domain = domainOf("alice");
        createCompany("alice", domain, randomRuc());

        // Row-level security fails closed: no domain set, no rows, even though companies exist
        long visible = QuarkusTransaction.requiringNew().call(() -> companyProvider.countCompanies());
        assertEquals(0, visible);
    }

    @jakarta.inject.Inject
    DomainAccess access;

    @jakarta.inject.Inject
    jakarta.persistence.EntityManager em;

    @Test
    void an_open_domain_cant_read_or_write_another_domains_rows() {
        UUID alices = domainOf("alice");
        UUID bobs = domainOf("bob");
        UUID bobsCompany = createCompany("bob", bobs, randomRuc());

        QuarkusTransaction.requiringNew().run(() -> {
            access.enterAsPlatform(alices);
            org.junit.jupiter.api.Assertions.assertNull(companyProvider.getCompany(bobsCompany).orElse(null));
        });
        // Writing a row for another domain violates the policy's WITH CHECK
        RuntimeException e = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () ->
                QuarkusTransaction.requiringNew().run(() -> {
                    access.enterAsPlatform(alices);
                    CompanyModel c = companyProvider.newCompany(io.github.projectopenubl.xhandler.utils.Ids.newId());
                    c.setDomainId(bobs);
                    c.setRuc(randomRuc());
                    c.setRazonSocial("Intrusa");
                    companyProvider.persist(c);
                    companyProvider.flush();
                }));
        assertTrue(rootMessage(e).contains("row-level security"), rootMessage(e));
    }

    @Test
    void the_app_runs_as_xhandler_app_and_cant_read_platform_tables() {
        UUID domain = domainOf("alice");
        QuarkusTransaction.requiringNew().run(() -> {
            access.enterAsPlatform(domain);
            Object[] who = (Object[]) em.createNativeQuery(
                            "SELECT current_user, (SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user)")
                    .getSingleResult();
            assertEquals("xhandler_app", who[0]);
            assertEquals(false, who[1]);
        });
        RuntimeException e = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () ->
                QuarkusTransaction.requiringNew().run(() -> {
                    access.enterAsPlatform(domain);
                    em.createNativeQuery("SELECT count(*) FROM xhandler.ruc_verification_failure").getSingleResult();
                }));
        assertTrue(rootMessage(e).contains("permission denied"), rootMessage(e));
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return String.valueOf(t.getMessage());
    }

    @Test
    void machine_clients_act_with_their_role() {
        UUID domain = createDomain("alice", "Clientes de máquina");
        // A machine client is a user once it called the API: service-account-<client id>
        String acme = asAcmeErp().get("/xhandler/default/api/v1/me").then().statusCode(200)
                .body("username", equalTo("service-account-acme-erp")).extract().path("id");
        // pulp's role assignments are superuser-only: olga gives the operator's per-model roles on the domain
        for (String role : java.util.List.of("xhandler.document_owner", "xhandler.company_viewer")) {
            as("olga").body(Map.of("role", role, "domain", "/xhandler/default/api/v1/domains/" + nameOf(domain) + "/"))
                    .post("/xhandler/default/api/v1/users/" + acme + "/roles").then().statusCode(org.hamcrest.Matchers.anyOf(
                            org.hamcrest.Matchers.is(201), org.hamcrest.Matchers.is(400)));
        }

        asAcmeErp().get("/xhandler/" + nameOf(domain) + "/api/v1/companies").then().statusCode(200);
        // Operators can't administer the domain
        asAcmeErp().body(Map.of("ruc", randomRuc(), "razon_social", "X")).post("/xhandler/" + nameOf(domain) + "/api/v1/companies")
                .then().statusCode(403).body(org.hamcrest.Matchers.containsString("No tiene permiso para realizar esta acción."));
        // Machine clients can't sign up
        asAcmeErp().body(Map.of("name", randomDomainName())).post("/xhandler/default/api/v1/domains").then().statusCode(403);

        // Only the superuser assigns roles
        as("alice").body(Map.of("role", "xhandler.company_viewer")).post("/xhandler/default/api/v1/users/" + acme + "/roles").then().statusCode(403);
    }

    @Test
    void locked_roles_are_pulpcores() {
        // core.domain_creator / owner / viewer (pulpcore/app/viewsets/domain.py)
        assertEquals(java.util.Set.of(Permission.ADD_DOMAIN), LockedRole.DOMAIN_CREATOR.permissions());
        assertTrue(LockedRole.DOMAIN_OWNER.permissions().containsAll(java.util.Set.of(Permission.VIEW_DOMAIN, Permission.CHANGE_DOMAIN,
                Permission.DELETE_DOMAIN, Permission.MANAGE_ROLES_DOMAIN)));
        assertEquals(java.util.Set.of(Permission.VIEW_DOMAIN), LockedRole.DOMAIN_VIEWER.permissions());
        // core.task_owner / viewer / user_dispatcher (viewsets/task.py)
        assertEquals(java.util.Set.of(Permission.ADD_TASK), LockedRole.TASK_USER_DISPATCHER.permissions());
        // every <model>_owner holds only permissions of its model; every viewer only its view permission
        for (LockedRole role : LockedRole.values()) {
            assertEquals(1, role.permissions().stream().map(Permission::model).distinct().count(), role.roleName());
            if (role.roleName().endsWith("_viewer")) {
                assertTrue(role.permissions().stream().allMatch(p -> p.codename().contains(".view_")), role.roleName());
            }
        }
        for (Permission p : Permission.values()) {
            assertTrue(p.codename().matches("xhandler\\.[a-z_]+"), p.codename());
        }
    }

    @Test
    void the_default_domain_exists_and_cant_be_changed_or_deleted() {
        // As pulpcore's: every installation has it. dave owns it here (the role is on it only)
        String dave = Api.userId("dave");
        int status = as("olga").body(Map.of("role", "xhandler.domain_owner", "content_object", "/xhandler/default/api/v1/domains/default/"))
                .post("/xhandler/default/api/v1/users/" + dave + "/roles").then().extract().statusCode();
        assertTrue(status == 201 || status == 400, "assigned now or by an earlier run: " + status);

        as("dave").queryParam("name", "default").get("/xhandler/default/api/v1/domains").then().statusCode(200).body("results.name", hasItem("default"));
        as("dave").get("/xhandler/default/api/v1/domains/default").then().statusCode(200).body("name", equalTo("default"));
        as("dave").body(Map.of("name", randomDomainName())).put("/xhandler/default/api/v1/domains/default").then().statusCode(409)
                .body(org.hamcrest.Matchers.containsString("El dominio predeterminado no se puede modificar ni eliminar."));
        as("dave").delete("/xhandler/default/api/v1/domains/default").then().statusCode(409).body(org.hamcrest.Matchers.containsString("El dominio predeterminado no se puede modificar ni eliminar."));
        // Nothing of it changes, as pulpcore's: not its description, not its labels
        as("dave").body(Map.of("name", "default", "description", "Otro")).put("/xhandler/default/api/v1/domains/default")
                .then().statusCode(409).body(org.hamcrest.Matchers.containsString("El dominio predeterminado no se puede modificar ni eliminar."));
        as("dave").body(Map.of("description", "Otro")).patch("/xhandler/default/api/v1/domains/default").then().statusCode(409);
        as("dave").body(Map.of("key", "a", "value", "b")).post("/xhandler/default/api/v1/domains/default/set_label").then().statusCode(409);
        given().get("/xhandler/api/v1/status").then().statusCode(200).body("domain_enabled", equalTo(true));
    }
}
