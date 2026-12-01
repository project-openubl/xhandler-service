package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.domainOf;
import static io.github.projectopenubl.xhandler.Api.nameOf;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Tasks as pulpcore's (DESIGN.md §10): shape, filters, cancel, delete, purge and reservations. */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class TaskTest {

    @Inject
    TestCompanies companies;

    @Inject
    EntityManager em;

    @Test
    void a_task_is_shaped_like_pulps_and_shares_its_domain() {
        UUID domain = domainOf("alice");
        String name = nameOf(domain);
        UUID company = companies.verified(domain, "fake");
        String period = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        String task = as("alice").body(Map.of("register", "sales", "format", "csv", "period", period))
                .post("/xhandler/" + name + "/api/v1/companies/" + company + "/reports").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", task));

        String id = task.substring(task.lastIndexOf("/", task.length() - 2) + 1, task.length() - 1);
        as("alice").get(task).then().statusCode(200)
                .body("xh_href", equalTo(task))
                .body("prn", equalTo("prn:xhandler.task:" + id))
                .body("name", equalTo("report.generate"))
                .body("state", equalTo("completed"))
                .body("worker", nullValue())
                .body("xh_domain", equalTo(io.github.projectopenubl.xhandler.Api.domainHref(domain)))
                .body("created_by", containsString("/users/"))
                .body("created_resources[0]", containsString("/reports/"))
                .body("created_resource_prns[0]", startsWith("prn:xhandler.report:"))
                // pulp's implicit lock: every task shares its domain
                .body("reserved_resources_record", hasItem("shared:prn:xhandler.domain:" + domain));

        String tasks = "/xhandler/" + name + "/api/v1/tasks";
        as("alice").queryParam("reserved_resources", "prn:xhandler.domain:" + domain).queryParam("name", "report.generate")
                .get(tasks).then().statusCode(200).body("count", greaterThanOrEqualTo(1)).body("results.name", hasItems("report.generate"));
        as("alice").queryParam("shared_resources", "prn:xhandler.domain:" + domain).queryParam("prn__in", "prn:xhandler.task:" + id)
                .get(tasks).then().statusCode(200).body("count", equalTo(1));
        as("alice").queryParam("exclusive_resources", "prn:xhandler.domain:" + domain).queryParam("xh_id__in", id)
                .get(tasks).then().statusCode(200).body("count", equalTo(0));
        as("alice").queryParam("state__in", "running,waiting").queryParam("xh_id__in", id).get(tasks).then().body("count", equalTo(0));
        as("alice").queryParam("bogus", "x").get(tasks).then().statusCode(400).body("errors[0]", equalTo("Invalid Filter: 'bogus'"));
    }

    @Test
    void a_waiting_task_is_canceled_by_patch_and_deleted_once_finished() {
        UUID domain = domainOf("alice");
        String tasks = "/xhandler/" + nameOf(domain) + "/api/v1/tasks/";
        UUID id = waitingTask(domain, "test.never", new String[0]);

        as("alice").body(Map.of("state", "running")).patch(tasks + id).then().statusCode(400).body("state[0]", containsString("canceled"));
        as("alice").delete(tasks + id).then().statusCode(409);
        as("alice").body(Map.of("state", "canceled")).patch(tasks + id).then().statusCode(200).body("state", equalTo("canceled"));
        as("alice").body(Map.of("state", "canceled")).patch(tasks + id).then().statusCode(409).body("state", equalTo("canceled"));
        as("alice").delete(tasks + id).then().statusCode(204);
        as("alice").get(tasks + id).then().statusCode(404);
    }

    @Test
    void purge_deletes_finished_tasks_in_a_task() {
        UUID domain = domainOf("alice");
        String tasks = "/xhandler/" + nameOf(domain) + "/api/v1/tasks/";
        UUID old = waitingTask(domain, "test.never", new String[0]);
        as("alice").body(Map.of("state", "canceled")).patch(tasks + old).then().statusCode(200);
        sql(domain, "UPDATE xhandler.job SET finished_at = now() - interval '2 days' WHERE id = '" + old + "'");

        String purge = as("alice").body(Map.of("finished_before", java.time.Instant.now().minusSeconds(3600).toString(), "states", java.util.List.of("canceled")))
                .post(tasks + "purge").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", purge));
        as("alice").get(tasks + old).then().statusCode(404);
        as("alice").body(Map.of("states", java.util.List.of("running"))).post(tasks + "purge").then().statusCode(400);
    }

    @Test
    void purge_deletes_only_the_tasks_its_caller_may_delete() {
        UUID domain = domainOf("alice");
        String tasks = "/xhandler/" + nameOf(domain) + "/api/v1/tasks/";
        UUID old = waitingTask(domain, "test.never", new String[0]);
        as("alice").body(Map.of("state", "canceled")).patch(tasks + old).then().statusCode(200);
        sql(domain, "UPDATE xhandler.job SET finished_at = now() - interval '2 days' WHERE id = '" + old + "'");
        Map<String, Object> body = Map.of("finished_before", java.time.Instant.now().minusSeconds(3600).toString(),
                "states", java.util.List.of("canceled"));

        // bob holds no role in alice's domain: as pulp's purge, his task deletes nothing of hers
        Api.userId("bob");
        String bobs = as("bob").body(body).post(tasks + "purge").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("bob", bobs));
        as("bob").get(bobs).then().statusCode(200).body("result.purged", equalTo(0));
        as("alice").get(tasks + old).then().statusCode(200);

        // The superuser may delete every task
        String olgas = as("olga").body(body).post(tasks + "purge").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("olga", olgas));
        as("alice").get(tasks + old).then().statusCode(404);
    }

    @Test
    void a_shared_reservation_waits_only_for_exclusive_holders() {
        UUID domain = domainOf("alice");
        String resource = "prn:xhandler.test:" + UUID.randomUUID();
        // In one transaction rolled back at the end: the workers never see these rows
        Object[] seen = new Object[3];
        org.junit.jupiter.api.Assertions.assertThrows(io.quarkus.narayana.jta.QuarkusTransactionException.class, () -> QuarkusTransaction.requiringNew().run(() -> {
            em.createNativeQuery("SELECT set_config('app.domain_id', :t, true)").setParameter("t", domain.toString()).getSingleResult();
            UUID sharer = insert(domain, "running", "shared:" + resource);
            UUID second = insert(domain, "waiting", "shared:" + resource);
            UUID exclusive = insert(domain, "waiting", resource);
            em.createNativeQuery("SELECT xhandler.unblock_jobs()").getSingleResult();
            Object secondFirst = unblockedAt(second);
            Object exclusiveFirst = unblockedAt(exclusive);
            // Once the sharers end, the exclusive one goes
            em.createNativeStatement("UPDATE xhandler.job SET state = 'canceled', finished_at = now(), unblocked_at = NULL WHERE id IN ('"
                    + sharer + "', '" + second + "')").execute();
            em.createNativeQuery("SELECT xhandler.unblock_jobs()").getSingleResult();
            Object exclusiveAfter = unblockedAt(exclusive);
            seen[0] = secondFirst;
            seen[1] = exclusiveFirst;
            seen[2] = exclusiveAfter;
            QuarkusTransaction.setRollbackOnly();
        }));
        org.junit.jupiter.api.Assertions.assertNotNull(seen[0], "a sharer doesn't block another sharer");
        assertNull(seen[1], "a sharer blocks an exclusive holder");
        org.junit.jupiter.api.Assertions.assertNotNull(seen[2], "the exclusive holder goes once the sharers end");
    }

    private UUID insert(UUID domain, String state, String resource) {
        UUID id = UUID.randomUUID();
        em.createNativeStatement("INSERT INTO xhandler.job (id, domain_id, name, state, reserved_resources, run_at) VALUES ('" + id + "', '" + domain
                + "', 'test.never', '" + state + "', ARRAY['" + resource + "'], now() - interval '1 second')").execute();
        return id;
    }

    private Object unblockedAt(UUID id) {
        return em.createNativeQuery("SELECT unblocked_at FROM xhandler.job WHERE id = '" + id + "'").getSingleResult();
    }

    @Test
    void an_update_that_changes_nothing_answers_the_domain_without_a_task() {
        UUID domain = domainOf("alice");
        String self = io.github.projectopenubl.xhandler.Api.domainHref(domain);
        String description = as("alice").get(self).then().extract().path("description");
        as("alice").body(description == null ? Map.of("name", nameOf(domain)) : Map.of("description", description)).patch(self).then().statusCode(200)
                .body("name", equalTo(nameOf(domain)));
    }

    /** A task that never starts by itself (run_at an hour ahead), reserving {@code resources}. */
    private UUID waitingTask(UUID domain, String name, String[] resources) {
        UUID id = UUID.randomUUID();
        sql(domain, "INSERT INTO xhandler.job (id, domain_id, name, reserved_resources, run_at) VALUES ('" + id + "', '" + domain + "', '" + name
                + "', ARRAY[" + String.join(",", java.util.Arrays.stream(resources).map(r -> "'" + r + "'").toList()) + "]::text[], now() + interval '1 hour')");
        return id;
    }

    private boolean unblocked(UUID domain, UUID id) {
        Object state = read(domain, "SELECT CASE WHEN unblocked_at IS NOT NULL OR state <> 'waiting' THEN 'yes' END FROM xhandler.job WHERE id = '" + id + "'");
        return "yes".equals(state);
    }

    private void sql(UUID domain, String statement) {
        QuarkusTransaction.requiringNew().run(() -> {
            em.createNativeQuery("SELECT set_config('app.domain_id', :t, true)").setParameter("t", domain.toString()).getSingleResult();
            em.createNativeStatement(statement).execute();
        });
    }

    private Object read(UUID domain, String query) {
        return QuarkusTransaction.requiringNew().call(() -> {
            em.createNativeQuery("SELECT set_config('app.domain_id', :t, true)").setParameter("t", domain.toString()).getSingleResult();
            return em.createNativeQuery(query).getResultList().stream().findFirst().orElse(null);
        });
    }
}
