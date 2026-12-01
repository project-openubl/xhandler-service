package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.createCompany;
import static io.github.projectopenubl.xhandler.Api.domainOf;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

import io.github.projectopenubl.xhandler.Api;
import io.quarkus.test.junit.QuarkusTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** pulpcore's BaseFilterSet on the lists: xh_id__in, prn__in, q expressions and ordering. */
@QuarkusTest
@io.quarkus.test.common.QuarkusTestResource(io.github.projectopenubl.xhandler.xml.EngineStub.class)
class BaseFiltersTest {

    @jakarta.inject.Inject
    TestCompanies companies;

    @jakarta.inject.Inject
    TestDocuments docs;

    @Test
    void groups_filter_by_id_prn_and_q_and_order_by_name() {
        String a = Api.randomName("bf-a");
        String b = Api.randomName("bf-b");
        String idA = as("olga").body(Map.of("name", a)).post("/xhandler/default/api/v1/groups").then().statusCode(201).extract().path("id");
        String idB = as("olga").body(Map.of("name", b)).post("/xhandler/default/api/v1/groups").then().statusCode(201).extract().path("id");
        String groups = "/xhandler/default/api/v1/groups";

        as("olga").queryParam("xh_id__in", idA + "," + idB).queryParam("ordering", "-name").get(groups).then().statusCode(200)
                .body("count", equalTo(2)).body("results.name", equalTo(List.of(b, a)));
        as("olga").queryParam("prn__in", "prn:xhandler.group:" + idA).get(groups).then().body("count", equalTo(1));
        as("olga").queryParam("q", "name=\"" + a + "\" OR name=\"" + b + "\"").get(groups).then().body("count", equalTo(2));
        as("olga").queryParam("q", "NOT name__startswith=bf- AND xh_id__in=" + idA).get(groups).then().body("count", equalTo(0));
        // An unknown filter in q, or an unknown ordering field, is a 400 as in pulp
        as("olga").queryParam("q", "nope=1").get(groups).then().statusCode(400);
        as("olga").queryParam("ordering", "nope").get(groups).then().statusCode(400);
    }

    @Test
    void roles_and_users_take_the_base_filters() {
        as("olga").queryParam("q", "name=xhandler.domain_owner OR name=xhandler.domain_viewer").get("/xhandler/default/api/v1/roles").then()
                .statusCode(200).body("count", equalTo(2));
        as("olga").queryParam("q", "locked=true AND name__startswith=xhandler.company_").queryParam("ordering", "name")
                .get("/xhandler/default/api/v1/roles").then().statusCode(200).body("results[0].name", equalTo("xhandler.company_creator"));
        String alice = Api.userId("alice");
        as("olga").queryParam("xh_id__in", alice).get("/xhandler/default/api/v1/users").then().statusCode(200).body("count", equalTo(1))
                .body("results[0].username", equalTo("alice"));
    }

    @Test
    void users_groups_and_roles_take_pulps_lookups() {
        Api.userId("alice");
        String users = "/xhandler/default/api/v1/users";
        // username is exact, as pulp's UserFilter; lookups for the rest
        as("olga").queryParam("username", "alic").get(users).then().statusCode(200).body("count", equalTo(0));
        as("olga").queryParam("username", "alice").get(users).then().body("count", equalTo(1));
        as("olga").queryParam("username__icontains", "ALIC").get(users).then().body("results.username", org.hamcrest.Matchers.hasItem("alice"));
        as("olga").queryParam("username__in", "alice,nadie").get(users).then().body("count", equalTo(1));

        String roles = "/xhandler/default/api/v1/roles";
        as("olga").queryParam("name__icontains", "DOMAIN_OWNER").get(roles).then().body("results.name", org.hamcrest.Matchers.hasItem("xhandler.domain_owner"));
        // pulp's RoleFilter: roles all of whose permissions are on domains, roles holding a permission
        as("olga").queryParam("for_object_type", "/xhandler/default/api/v1/domains/").get(roles).then().statusCode(200)
                .body("results.name", org.hamcrest.Matchers.hasItems("xhandler.domain_owner", "xhandler.domain_viewer"))
                .body("results.name", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("xhandler.company_owner")));
        as("olga").queryParam("contains_permission", "xhandler.delete_domain").get(roles).then()
                .body("results.name", org.hamcrest.Matchers.hasItem("xhandler.domain_owner"))
                .body("results.name", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("xhandler.domain_viewer")));

        String group = Api.randomName("lk");
        String id = as("olga").body(Map.of("name", group)).post("/xhandler/default/api/v1/groups").then().statusCode(201).extract().path("id");
        as("olga").queryParam("name", group.substring(0, 6)).get("/xhandler/default/api/v1/groups").then().body("count", equalTo(0));
        as("olga").queryParam("name__icontains", group.substring(0, 6).toUpperCase()).queryParam("xh_id__in", id)
                .get("/xhandler/default/api/v1/groups").then().body("count", equalTo(1));
        as("olga").body(Map.of("username", "alice")).post("/xhandler/default/api/v1/groups/" + id + "/users").then().statusCode(201);
        as("olga").queryParam("q", "username=alice").get("/xhandler/default/api/v1/groups/" + id + "/users").then().statusCode(200)
                .body("count", equalTo(1));
        as("olga").queryParam("q", "username=nadie").get("/xhandler/default/api/v1/groups/" + id + "/users").then().body("count", equalTo(0));
    }

    @Test
    void tasks_take_q_href_and_pulps_deprecated_worker_filter() {
        UUID domain = domainOf("alice");
        String tasks = "/xhandler/" + nameOf(domain) + "/api/v1/tasks";
        UUID company = companies.verified(domain, "fake");
        String period = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
        String href = as("alice").body(Map.of("register", "sales", "format", "csv", "period", period))
                .post("/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company + "/reports").then().statusCode(202).extract().path("task");
        Api.awaitTask("alice", href);
        as("alice").queryParam("xh_href__in", href).get(tasks).then().body("count", equalTo(1));
        as("alice").queryParam("q", "xh_href__in=\"" + href + "\" AND NOT state=waiting").get(tasks).then().statusCode(200);
        as("alice").queryParam("worker", "any").get(tasks).then().statusCode(200).body("count", equalTo(0));
        as("alice").queryParam("parent_task", href).get(tasks).then().statusCode(200);
        // Always allowed, as pulp's filters.py
        as("alice").queryParam("minimal", "true").queryParam("format", "json").get(tasks).then().statusCode(200);
    }

    @Test
    void companies_filter_by_ruc_razon_social_and_q() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);
        String base = "/xhandler/" + nameOf(domain) + "/api/v1/companies";
        as("alice").queryParam("ruc", ruc).get(base).then().statusCode(200).body("count", equalTo(1)).body("results[0].id",
                equalTo(company.toString()));
        as("alice").queryParam("q", "ruc=" + ruc + " OR xh_id__in=" + UUID.randomUUID()).get(base).then().body("count", equalTo(1));
        as("alice").queryParam("prn__in", "prn:xhandler.company:" + company).queryParam("ordering", "-xh_created").get(base).then()
                .body("results.id", hasItem(company.toString()));
    }

    @Test
    void documents_take_q_ordering_and_their_own_filters() {
        UUID domain = domainOf("alice");
        UUID company = companies.verified(domain, "fake");
        UUID accepted = docs.pending(domain, company, "fake:bill", d -> d.setStatus("accepted")).id();
        UUID rejected = docs.pending(domain, company, "fake:bill", d -> d.setStatus("rejected")).id();
        String base = "/xhandler/" + nameOf(domain) + "/api/v1/documents";
        // The list's own filter (company_id) combined with q over its filterset
        as("alice").queryParam("company_id", company).queryParam("q", "status=accepted OR status=rejected").queryParam("ordering", "xh_created")
                .get(base).then().statusCode(200).body("count", equalTo(2)).body("results.id", equalTo(List.of(accepted.toString(),
                        rejected.toString())));
        as("alice").queryParam("xh_id__in", rejected).get(base).then().body("count", equalTo(1)).body("results[0].id", equalTo(rejected.toString()));
        as("alice").queryParam("company_id", company).queryParam("q", "NOT status=accepted").get(base).then().body("count", equalTo(1));
        as("alice").queryParam("q", "nope=1").get(base).then().statusCode(400);
    }

    @Test
    void drafts_receptions_reports_and_notifications_take_the_base_filters() {
        UUID domain = domainOf("alice");
        String base = "/xhandler/" + nameOf(domain) + "/api/v1/";
        UUID company = companies.verified(domain, "fake");
        as("alice").queryParam("xh_id__in", UUID.randomUUID()).get(base + "drafts").then().statusCode(200).body("count", equalTo(0));
        as("alice").queryParam("q", "status=draft").queryParam("ordering", "-xh_created").get(base + "drafts").then().statusCode(200);
        as("alice").queryParam("q", "fecha_emision__gte=2020-01-01").get(base + "companies/" + company + "/receptions").then().statusCode(200);
        as("alice").queryParam("ordering", "period").get(base + "companies/" + company + "/reports").then().statusCode(200);
        as("alice").queryParam("q", "unread=true").get(base + "notifications").then().statusCode(200);
        as("alice").queryParam("search", "x").queryParam("ordering", "-key").get(base + "companies/" + company + "/catalogs/customer").then()
                .statusCode(200);
    }

    @Test
    void users_groups_roles_and_companies_carry_href_and_prn() {
        String alice = Api.userId("alice");
        as("olga").get("/xhandler/default/api/v1/users/" + alice).then().statusCode(200)
                .body("xh_href", equalTo("/xhandler/default/api/v1/users/" + alice + "/")).body("prn", equalTo("prn:xhandler.user:" + alice));
        String group = as("olga").body(Map.of("name", Api.randomName("bf-href"))).post("/xhandler/default/api/v1/groups").then().statusCode(201)
                .body("prn", org.hamcrest.Matchers.startsWith("prn:xhandler.group:")).extract().path("id");
        as("olga").get("/xhandler/default/api/v1/groups/" + group).then().body("xh_href", equalTo("/xhandler/default/api/v1/groups/" + group + "/"));
        as("olga").queryParam("name", "xhandler.domain_owner").get("/xhandler/default/api/v1/roles").then()
                .body("results[0].prn", org.hamcrest.Matchers.startsWith("prn:xhandler.role:"))
                .body("results[0].xh_created", org.hamcrest.Matchers.notNullValue());
        UUID domain = domainOf("alice");
        UUID company = createCompany("alice", domain, randomRuc());
        as("alice").get("/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company).then().statusCode(200)
                .body("xh_href", equalTo("/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company + "/"))
                .body("prn", equalTo("prn:xhandler.company:" + company));
    }
}
