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

    private static final String DOMAINS = "/xhandler/default/api/v1/domains";

    /** A create body with pulp's required storage (FileSystem in the tests' directory). */
    static Map<String, Object> domain(String name, Map<String, Object> extra) {
        Map<String, Object> body = new java.util.LinkedHashMap<>(Map.of("name", name, "storage_class", "xhandler.storage.FileSystem",
                "storage_settings", Map.of("location", Api.fileSystemLocation())));
        body.putAll(extra);
        return body;
    }

    @Test
    void creating_a_domain_needs_add_domain_and_makes_the_creator_its_owner() {
        // As pulpcore's core.add_domain: without the domain creator role it's 403
        as("carol").body(domain(randomDomainName(), Map.of())).post(DOMAINS).then().statusCode(403);

        Api.canCreateDomains("alice");
        String name = randomDomainName();
        String href = as("alice").body(domain(name, Map.of("description", "  Otra SAC  ", "xh_labels", Map.of("env", "prod"))))
                .post(DOMAINS)
                .then().statusCode(201)
                .body("name", equalTo(name))
                .body("description", equalTo("Otra SAC"))
                .body("xh_labels.env", equalTo("prod"))
                .body("xh_created", org.hamcrest.Matchers.notNullValue())
                .body("xh_last_updated", org.hamcrest.Matchers.notNullValue())
                .body("storage_class", equalTo("xhandler.storage.FileSystem"))
                .body("storage_settings.location", equalTo(Api.fileSystemLocation()))
                .body("storage_settings.file_permissions_mode", equalTo(0644))
                .body("storage_settings.hidden_fields", hasSize(0))
                .body("redirect_to_object_storage", equalTo(true))
                .body("$", not(org.hamcrest.Matchers.hasKey("id")))
                .extract().path("xh_href");
        UUID id = Api.idOfHref(href);
        // pulp's pulp_href: by pk, under the default domain
        assertEquals(DOMAINS + "/" + id + "/", href);
        as("alice").get(href).then().statusCode(200).body("name", equalTo(name)).body("prn", equalTo("prn:xhandler.domain:" + id));
        // pulp's creation hook: domain_owner on the Domain object
        as("alice").get(href + "my_permissions").then().statusCode(200).body("permissions", hasItem("xhandler.delete_domain"));
        // Listed from any domain's prefix: the list ignores it
        as("alice").queryParam("name", name).get("/xhandler/" + name + "/api/v1/domains").then().statusCode(200).body("count", equalTo(1));
        // pulp's serializer: storage_class is required, and fields it doesn't declare are refused
        as("alice").body(Map.of("name", randomDomainName())).post(DOMAINS).then().statusCode(400).body("storage_class", org.hamcrest.Matchers.notNullValue());
        as("alice").body(domain(randomDomainName(), Map.of("plan", "oro"))).post(DOMAINS).then().statusCode(400)
                .body("plan", org.hamcrest.Matchers.contains("Campo inesperado."));
    }

    @Test
    void the_list_is_paged_and_filtered_as_pulpcore() {
        String prefix = "lst" + UUID.randomUUID().toString().substring(0, 8);
        Api.canCreateDomains("alice");
        java.util.Map<String, String> hrefs = new java.util.HashMap<>();
        for (String suffix : new String[] {"-b", "-a", "-c"}) {
            String href = as("alice").body(domain(prefix + suffix, Map.of("xh_labels", Map.of("tier", suffix.equals("-a") ? "gold" : "silver", "k", "x"))))
                    .post(DOMAINS).then().statusCode(201).extract().path("xh_href");
            hrefs.put(suffix, href);
        }
        // pulp's default ordering: newest first
        as("alice").queryParam("name__contains", prefix).get(DOMAINS).then().statusCode(200)
                .body("results.name", org.hamcrest.Matchers.contains(prefix + "-c", prefix + "-a", prefix + "-b"))
                .body("count", equalTo(3)).body("next", org.hamcrest.Matchers.nullValue()).body("previous", org.hamcrest.Matchers.nullValue());
        as("alice").queryParam("name__icontains", prefix.toUpperCase()).queryParam("ordering", "-name").queryParam("limit", 2).get(DOMAINS)
                .then().statusCode(200).body("results.name", org.hamcrest.Matchers.contains(prefix + "-c", prefix + "-b"))
                .body("count", equalTo(3)).body("next", org.hamcrest.Matchers.containsString("offset=2"));
        as("alice").queryParam("name__in", prefix + "-a," + prefix + "-c").get(DOMAINS).then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("name", prefix + "-a").get(DOMAINS).then().statusCode(200).body("results", hasSize(1));
        as("alice").queryParam("name__iexact", prefix.toUpperCase() + "-C").get(DOMAINS).then().statusCode(200).body("results", hasSize(1));
        as("alice").queryParam("name__startswith", prefix).queryParam("ordering", "name").get(DOMAINS).then().statusCode(200)
                .body("results.name", org.hamcrest.Matchers.contains(prefix + "-a", prefix + "-b", prefix + "-c"));
        as("alice").queryParam("name__regex", "^" + prefix + "-[ab]$").get(DOMAINS).then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("name__iregex", "^" + prefix.toUpperCase() + "-c$").get(DOMAINS).then().statusCode(200).body("results", hasSize(1));
        // PostgreSQL parses the pattern (never Java): a broken or overlong one is a field error
        as("alice").queryParam("name__regex", "([a-").get(DOMAINS).then().statusCode(400)
                .body("name__regex[0]", equalTo("Expresión regular no válida."));
        as("alice").queryParam("name__iregex", "a".repeat(201)).get(DOMAINS).then().statusCode(400)
                .body("name__iregex[0]", org.hamcrest.Matchers.containsString("demasiado larga"));
        // pulpcore's label selector
        as("alice").queryParam("name__contains", prefix).queryParam("xh_label_select", "tier=gold").get(DOMAINS)
                .then().statusCode(200).body("results.name", org.hamcrest.Matchers.contains(prefix + "-a"));
        as("alice").queryParam("name__contains", prefix).queryParam("xh_label_select", "tier!=gold,k").get(DOMAINS)
                .then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("name__contains", prefix).queryParam("xh_label_select", "tier~SIL").get(DOMAINS)
                .then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("name__contains", prefix).queryParam("xh_label_select", "!tier").get(DOMAINS)
                .then().statusCode(200).body("results", hasSize(0));
        as("alice").queryParam("xh_label_select", "!tier=gold").get(DOMAINS).then().statusCode(400);
        // pulp's base filters: ids, hrefs, PRNs
        UUID a = Api.idOfHref(hrefs.get("-a"));
        as("alice").queryParam("xh_id__in", a.toString()).get(DOMAINS).then().statusCode(200).body("results.name", org.hamcrest.Matchers.contains(prefix + "-a"));
        as("alice").queryParam("prn__in", "prn:xhandler.domain:" + a).get(DOMAINS).then().statusCode(200).body("results", hasSize(1));
        as("alice").queryParam("xh_href__in", hrefs.get("-a") + "," + hrefs.get("-b")).get(DOMAINS).then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("xh_id__in", "no-es-uuid").get(DOMAINS).then().statusCode(400);
        // pulp's q: NOT, AND, OR, parentheses, quoted values
        as("alice").queryParam("q", "name__startswith=" + prefix + " AND NOT xh_label_select=\"tier=gold\"").get(DOMAINS).then().statusCode(200)
                .body("results", hasSize(2));
        as("alice").queryParam("q", "name=" + prefix + "-a OR name=" + prefix + "-b").get(DOMAINS).then().statusCode(200).body("results", hasSize(2));
        as("alice").queryParam("q", "(name=" + prefix + "-a OR name=" + prefix + "-b) AND xh_label_select=\"tier=silver\"").get(DOMAINS).then()
                .statusCode(200).body("results.name", org.hamcrest.Matchers.contains(prefix + "-b"));
        as("alice").queryParam("q", "name=").get(DOMAINS).then().statusCode(400).body("q", org.hamcrest.Matchers.contains("Error de sintaxis en la expresión."));
        as("alice").queryParam("q", "plan=oro").get(DOMAINS).then().statusCode(400).body("q", org.hamcrest.Matchers.contains("El filtro 'plan' no existe."));
        as("alice").queryParam("q", "name=a OR name=b OR name=c OR name=d OR name=e OR name=f OR name=g OR name=h").get(DOMAINS).then().statusCode(400)
                .body("q", org.hamcrest.Matchers.contains("La expresión del filtro supera la complejidad permitida."));
        // Ordering only by the model's fields
        as("alice").queryParam("ordering", "plan").get(DOMAINS).then().statusCode(400);
        // drf_queryfields
        as("alice").queryParam("name", prefix + "-a").queryParam("fields", "name,xh_href").get(DOMAINS).then().statusCode(200)
                .body("results[0].keySet()", org.hamcrest.Matchers.containsInAnyOrder("name", "xh_href"));
        as("alice").queryParam("name", prefix + "-a").queryParam("exclude_fields", "storage_settings").get(DOMAINS).then().statusCode(200)
                .body("results[0]", not(org.hamcrest.Matchers.hasKey("storage_settings"))).body("results[0].name", equalTo(prefix + "-a"));
        as("alice").queryParam("plan", "oro").get(DOMAINS).then().statusCode(400);
    }

    @Test
    void labels_are_set_and_unset_one_by_one() {
        UUID domain = createDomain("alice", "Etiquetas SAC");
        String self = Api.domainHref(domain);
        as("alice").body(Map.of("key", "equipo", "value", "ventas")).post(self + "set_label").then().statusCode(201)
                .body("key", equalTo("equipo")).body("value", equalTo("ventas"));
        as("alice").get(self).then().body("xh_labels.equipo", equalTo("ventas"));
        as("alice").body(Map.of("key", "mal(clave)", "value", "x")).post(self + "set_label").then().statusCode(400);
        as("alice").body(Map.of("key", "ok", "value", "con (paréntesis)")).post(self + "set_label").then().statusCode(400);
        as("alice").body(Map.of("key", "equipo")).post(self + "unset_label").then().statusCode(201)
                .body("key", equalTo("equipo")).body("value", equalTo("ventas"));
        as("alice").body(Map.of("key", "equipo")).post(self + "unset_label").then().statusCode(400);
        as("alice").get(self).then().body("xh_labels", org.hamcrest.Matchers.anEmptyMap());
    }

    @Test
    void every_domain_has_its_status() {
        UUID domain = domainOf("alice");
        // pulp's per-domain status: public, the same body
        given().get("/xhandler/" + nameOf(domain) + "/api/v1/status").then().statusCode(200)
                .body("database", equalTo(true)).body("domain_enabled", equalTo(true));
        given().get("/xhandler/" + randomDomainName() + "/api/v1/status").then().statusCode(404);
    }

    @Test
    void names_are_slugs_of_at_most_50_characters() {
        Api.canCreateDomains("alice");
        for (String invalid : new String[] {"", "con espacio", "acentuación", "punto.final", "barra/x", "a".repeat(51)}) {
            as("alice").body(domain(invalid, Map.of())).post(DOMAINS).then().statusCode(400);
        }
        // Reserved as in pulpcore, any case
        for (String reserved : new String[] {"api", "Content"}) {
            as("alice").body(domain(reserved, Map.of())).post(DOMAINS).then().statusCode(400);
        }
        // Letters of any case, digits, hyphens and underscores; exactly 50 is fine
        String name = ("Ok_" + UUID.randomUUID()).substring(0, 39) + "-" + "x".repeat(10);
        assertEquals(50, name.length());
        as("alice").body(domain(name, Map.of())).post(DOMAINS).then().statusCode(201).body("name", equalTo(name));
    }

    @Test
    void names_are_unique() {
        Api.canCreateDomains("alice");
        Api.canCreateDomains("bob");
        String name = randomDomainName();
        as("alice").body(domain(name, Map.of())).post(DOMAINS).then().statusCode(201);
        as("bob").body(domain(name, Map.of())).post(DOMAINS)
                .then().statusCode(400).body("name", org.hamcrest.Matchers.contains("Ya existe un dominio con ese nombre."));
        // Case-sensitive, as in pulpcore
        as("bob").body(domain(name.toUpperCase(), Map.of())).post(DOMAINS).then().statusCode(201);
    }

    @Test
    void renaming_moves_the_domain_to_its_new_path_once_its_task_runs() {
        UUID domain = createDomain("alice", "Antes SAC");
        String self = Api.domainHref(domain);
        String before = nameOf(domain);
        String after = randomDomainName();

        // Asynchronous, as pulpcore's AsyncUpdateMixin: 202 with the task; a PUT carries the whole domain
        String task = as("alice").body(domain(after, Map.of("description", "Después SAC"))).put(self)
                .then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", task));
        named(domain, after);
        as("alice").get(self).then().statusCode(200).body("name", equalTo(after)).body("description", equalTo("Después SAC"))
                .body("xh_labels", org.hamcrest.Matchers.anEmptyMap());

        // The old name stops resolving; the new one works for every resource
        as("alice").get("/xhandler/" + before + "/api/v1/companies").then().statusCode(404);
        as("alice").get("/xhandler/" + after + "/api/v1/companies").then().statusCode(200);
        // The old name is free again
        Api.canCreateDomains("bob");
        as("bob").body(domain(before, Map.of())).post(DOMAINS).then().statusCode(201);

        // PATCH changes only what it carries; nothing to change answers the domain (200, no task)
        String patched = as("alice").body(Map.of("xh_labels", Map.of("a", "b"))).patch(self).then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", patched));
        as("alice").get(self).then().body("description", equalTo("Después SAC")).body("xh_labels.a", equalTo("b"));
        as("alice").body(Map.of("xh_labels", Map.of("a", "b"))).patch(self).then().statusCode(200).body("name", equalTo(after));

        // Taken, reserved and invalid names and bad labels are refused at once
        String taken = nameOf(createDomain("alice", "Otra"));
        as("alice").body(domain(taken, Map.of())).put(self).then().statusCode(400).body("name", org.hamcrest.Matchers.notNullValue());
        as("alice").body(domain("no válido", Map.of())).put(self).then().statusCode(400);
        as("alice").body(Map.of("name", "api")).patch(self).then().statusCode(400);
        as("alice").body(Map.of("xh_labels", Map.of("x", "(y)"))).patch(self).then().statusCode(400);
        as("alice").body(Map.of("plan", "oro")).patch(self).then().statusCode(400);
        // Strangers can't change it
        as("bob").body(Map.of("name", randomDomainName())).patch(self).then().statusCode(org.hamcrest.Matchers.anyOf(
                org.hamcrest.Matchers.is(403), org.hamcrest.Matchers.is(404)));
    }

    @Test
    void domains_are_invisible_to_other_people() {
        UUID alices = domainOf("alice");
        createCompany("alice", alices, randomRuc());
        domainOf("bob");

        as("bob").queryParam("name", nameOf(alices)).get(DOMAINS).then().statusCode(200).body("results", hasSize(0));
        // Unknown and foreign domains look the same: 404, nothing leaks
        as("bob").get(Api.domainHref(alices)).then().statusCode(404).body(org.hamcrest.Matchers.containsString("No encontrado."));
        as("bob").get(Api.domainHref(UUID.randomUUID())).then().statusCode(404);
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
            as("olga").body(Map.of("role", role, "domain", Api.domainHref(domain)))
                    .post("/xhandler/default/api/v1/users/" + acme + "/roles").then().statusCode(org.hamcrest.Matchers.anyOf(
                            org.hamcrest.Matchers.is(201), org.hamcrest.Matchers.is(400)));
        }

        asAcmeErp().get("/xhandler/" + nameOf(domain) + "/api/v1/companies").then().statusCode(200);
        // Operators can't administer the domain
        asAcmeErp().body(Map.of("ruc", randomRuc(), "razon_social", "X")).post("/xhandler/" + nameOf(domain) + "/api/v1/companies")
                .then().statusCode(403).body(org.hamcrest.Matchers.containsString("No tiene permiso para realizar esta acción."));
        // Machine clients can't sign up
        asAcmeErp().body(domain(randomDomainName(), Map.of())).post(DOMAINS).then().statusCode(403);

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
    void the_default_domain_exists_on_the_installation_storage_and_cant_be_changed_or_deleted() {
        // As pulpcore's: every installation has it. dave owns it here (the role is on it only)
        String self = as("olga").queryParam("name", "default").get(DOMAINS).then().statusCode(200).body("count", equalTo(1))
                .extract().path("results[0].xh_href");
        assertEquals(DOMAINS + "/" + Api.idOfHref(self) + "/", self);
        String dave = Api.userId("dave");
        int status = as("olga").body(Map.of("role", "xhandler.domain_owner", "content_object", self))
                .post("/xhandler/default/api/v1/users/" + dave + "/roles").then().extract().statusCode();
        assertTrue(status == 201 || status == 400, "assigned now or by an earlier run: " + status);

        // Its storage is the installation's (the tests run on a directory)
        as("dave").get(self).then().statusCode(200).body("name", equalTo("default"))
                .body("storage_class", equalTo("xhandler.storage.FileSystem"))
                .body("storage_settings.location", org.hamcrest.Matchers.endsWith("test-files"));
        // pulp's ValidationError bodies: a list with the message
        as("dave").body(domain(randomDomainName(), Map.of())).put(self).then().statusCode(400)
                .body("[0]", equalTo("El dominio predeterminado no se puede modificar."));
        as("dave").body(Map.of("description", "Otro")).patch(self).then().statusCode(400);
        as("dave").delete(self).then().statusCode(400).body("[0]", equalTo("El dominio predeterminado no se puede eliminar."));
        as("olga").body(Map.of("storage_class", "xhandler.storage.FileSystem", "storage_settings", Map.of("location", Api.fileSystemLocation())))
                .post("/xhandler/default/api/v1/domains/migrate").then().statusCode(400)
                .body("[0]", equalTo("El dominio predeterminado no se puede migrar."));
        // Labels aren't blocked, as pulp's LabelsMixin (it bypasses the default-domain hook)
        as("dave").body(Map.of("key", "pruebas", "value", "si")).post(self + "set_label").then().statusCode(201);
        as("dave").body(Map.of("key", "pruebas")).post(self + "unset_label").then().statusCode(201);
        given().get("/xhandler/api/v1/status").then().statusCode(200).body("domain_enabled", equalTo(true));
    }
}
