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
        given().get("/api/v1/domains").then().statusCode(401);
    }

    @Test
    void signup_creates_domains_owned_by_the_person() {
        UUID domain = domainOf("alice");
        as("alice").get("/api/v1/domains").then().statusCode(200)
                .body("id", hasItem(domain.toString()))
                .body("find { it.id == '" + domain + "' }.permissions", org.hamcrest.Matchers.hasItem("xhandler.delete_domain"));

        // No limit per person: plans and signup abuse are handled outside the service
        String name = randomDomainName();
        String another = as("alice").body(Map.of("name", name, "description", "  Otra SAC  ")).post("/api/v1/domains")
                .then().statusCode(201).body("$", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasKey("plan")))
                .body("name", equalTo(name))
                .body("description", equalTo("Otra SAC"))
                .extract().path("id");
        as("alice").get("/api/v1/domains").then().statusCode(200)
                .body("find { it.id == '" + another + "' }.permissions", org.hamcrest.Matchers.hasItem("xhandler.delete_domain"))
                .body("find { it.id == '" + another + "' }.name", equalTo(name));
        as("alice").get("/api/v1/domains/" + name).then().statusCode(200).body("id", equalTo(another));
    }

    @Test
    void names_are_slugs_of_at_most_50_characters() {
        for (String invalid : new String[] {"", "con espacio", "acentuación", "punto.final", "barra/x", "a".repeat(51)}) {
            as("alice").body(Map.of("name", invalid)).post("/api/v1/domains")
                    .then().statusCode(422).body("kind", equalTo("invalid_request"));
        }
        // Letters of any case, digits, hyphens and underscores; exactly 50 is fine
        String name = ("Ok_" + UUID.randomUUID()).substring(0, 39) + "-" + "x".repeat(10);
        assertEquals(50, name.length());
        as("alice").body(Map.of("name", name)).post("/api/v1/domains").then().statusCode(201).body("name", equalTo(name));
    }

    @Test
    void names_are_unique() {
        String name = randomDomainName();
        as("alice").body(Map.of("name", name)).post("/api/v1/domains").then().statusCode(201);
        as("bob").body(Map.of("name", name)).post("/api/v1/domains")
                .then().statusCode(409).body("kind", equalTo("name_taken")).body("message", equalTo("Ya existe un dominio con ese nombre."));
        // Case-sensitive, as in pulpcore
        as("bob").body(Map.of("name", name.toUpperCase())).post("/api/v1/domains").then().statusCode(201);
    }

    @Test
    void renaming_moves_the_domain_to_its_new_path() {
        UUID domain = createDomain("alice", "Antes SAC");
        String before = nameOf(domain);
        String after = randomDomainName();

        as("alice").body(Map.of("name", after, "description", "Después SAC")).put("/api/v1/domains/" + before).then().statusCode(200)
                .body("id", equalTo(domain.toString()))
                .body("name", equalTo(after))
                .body("description", equalTo("Después SAC"));
        named(domain, after);

        // The old name stops resolving at once; the new one works for every resource
        as("alice").get("/api/v1/domains/" + before).then().statusCode(404);
        as("alice").get("/api/v1/domains/" + before + "/companies").then().statusCode(404);
        as("alice").get("/api/v1/domains/" + after).then().statusCode(200).body("name", equalTo(after));
        as("alice").get("/api/v1/domains/" + after + "/companies").then().statusCode(200);
        // The old name is free again
        as("bob").body(Map.of("name", before)).post("/api/v1/domains").then().statusCode(201);

        // Taken and invalid names are refused
        String taken = nameOf(createDomain("alice", "Otra"));
        as("alice").body(Map.of("name", taken)).put("/api/v1/domains/" + after).then().statusCode(409).body("kind", equalTo("name_taken"));
        as("alice").body(Map.of("name", "no válido")).put("/api/v1/domains/" + after).then().statusCode(422)
                .body("kind", equalTo("invalid_request"));
        // Strangers can't rename it, and can't tell it exists
        as("bob").body(Map.of("name", randomDomainName())).put("/api/v1/domains/" + after).then().statusCode(404);
    }

    @Test
    void signup_requires_a_verified_email() {
        as("dave").body(Map.of("name", randomDomainName(), "description", "Dave SAC")).post("/api/v1/domains")
                .then().statusCode(403).body("kind", equalTo("email_not_verified"));
    }

    @Test
    void domains_are_invisible_to_other_people() {
        UUID alices = domainOf("alice");
        createCompany("alice", alices, randomRuc());
        domainOf("bob");

        as("bob").get("/api/v1/domains").then().statusCode(200).body("id", not(hasItem(alices.toString())));
        // Unknown and foreign domains look the same: 404, nothing leaks
        as("bob").get("/api/v1/domains/" + nameOf(alices)).then().statusCode(404).body("kind", equalTo("not_found"));
        as("bob").get("/api/v1/domains/" + nameOf(alices) + "/companies").then().statusCode(404);
        as("bob").get("/api/v1/domains/" + randomDomainName() + "/companies").then().statusCode(404);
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
        String acme = asAcmeErp().get("/api/v1/me").then().statusCode(200)
                .body("username", equalTo("service-account-acme-erp")).extract().path("id");
        as("alice").body(Map.of("role", "xhandler.domain_operator", "users", java.util.List.of("service-account-acme-erp")))
                .post("/api/v1/domains/" + nameOf(domain) + "/roles/add")
                .then().statusCode(200);

        asAcmeErp().get("/api/v1/domains/" + nameOf(domain) + "/companies").then().statusCode(200);
        // Operators can't administer the domain
        asAcmeErp().body(Map.of("ruc", randomRuc(), "razon_social", "X")).post("/api/v1/domains/" + nameOf(domain) + "/companies")
                .then().statusCode(403).body("kind", equalTo("forbidden"));
        // Machine clients can't sign up
        asAcmeErp().body(Map.of("name", randomDomainName())).post("/api/v1/domains").then().statusCode(403);

        // A domain admin assigns through the user's roles too, on their domain only
        as("alice").body(Map.of("role", "xhandler.domain_operator", "domain", nameOf(domain)))
                .post("/api/v1/users/" + acme + "/roles")
                .then().statusCode(409).body("kind", equalTo("role_assigned"));
        as("alice").body(Map.of("role", "xhandler.domain_operator")).post("/api/v1/users/" + acme + "/roles").then().statusCode(403);
    }

    @Test
    void locked_roles_follow_the_permission_levels() {
        assertTrue(LockedRole.DOMAIN_OWNER.permissions().contains(Permission.DELETE_DOMAIN));
        assertTrue(!LockedRole.DOMAIN_ADMIN.permissions().contains(Permission.DELETE_DOMAIN));
        assertTrue(LockedRole.DOMAIN_ADMIN.permissions().contains(Permission.MANAGE_ROLES_DOMAIN));
        assertTrue(LockedRole.DOMAIN_OPERATOR.permissions().contains(Permission.EMIT_DOCUMENT));
        assertTrue(!LockedRole.DOMAIN_OPERATOR.permissions().contains(Permission.ADD_COMPANY));
        assertTrue(LockedRole.DOMAIN_VIEWER.permissions().stream().allMatch(p -> p.level() == Permission.Level.VIEWER));
        assertTrue(LockedRole.DOMAIN_OWNER.permissions().stream().allMatch(p -> p.scope() == Permission.Scope.DOMAIN));
        assertTrue(LockedRole.IAM_ADMIN.permissions().stream().allMatch(p -> p.scope() == Permission.Scope.GLOBAL));
        assertTrue(!LockedRole.IAM_VIEWER.permissions().contains(Permission.CHANGE_USER));
        for (Permission p : Permission.values()) {
            assertTrue(p.codename().matches("xhandler\\.[a-z_]+"), p.codename());
        }
    }

    @Test
    void the_default_domain_exists_and_cant_be_renamed_or_deleted() {
        // As pulpcore's: every installation has it. dave owns it here (the role is on it only)
        String dave = Api.userId("dave");
        int status = as("olga").body(Map.of("role", "xhandler.domain_owner", "domain", "default"))
                .post("/api/v1/users/" + dave + "/roles").then().extract().statusCode();
        assertTrue(status == 201 || status == 409, "assigned now or by an earlier run: " + status);

        as("dave").get("/api/v1/domains").then().statusCode(200).body("name", hasItem("default"));
        as("dave").get("/api/v1/domains/default").then().statusCode(200).body("name", equalTo("default"));
        as("dave").body(Map.of("name", randomDomainName())).put("/api/v1/domains/default").then().statusCode(409)
                .body("kind", equalTo("default_domain"));
        as("dave").delete("/api/v1/domains/default").then().statusCode(409).body("kind", equalTo("default_domain"));
        // Its description can still change
        as("dave").body(Map.of("name", "default", "description", "Dominio predeterminado")).put("/api/v1/domains/default")
                .then().statusCode(200);
        given().get("/api/v1/status").then().statusCode(200).body("domain_enabled", equalTo(true));
    }
}
