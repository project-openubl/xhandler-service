package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.randomDomainName;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.files.FakeS3;
import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.handlers.RecoveryJob;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import tools.jackson.databind.json.JsonMapper;
import static org.awaitility.Awaitility.await;

import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Per-domain storage, migrate and redirect to object storage, as pulpcore's (DESIGN.md §6). */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class DomainStorageTest {

    @Inject
    TestCompanies companies;

    @Inject
    TestDocuments docs;

    @Inject
    FileStore files;

    @Inject
    RecoveryJob recovery;

    @Inject
    EntityManager em;

    FakeS3 s3;

    @BeforeEach
    void setUp() throws Exception {
        s3 = new FakeS3("tenant-a", "tenant-b");
        Api.canCreateDomains("alice");
    }

    @AfterEach
    void tearDown() {
        s3.close();
    }

    Map<String, Object> s3Settings(String bucket) {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("endpoint", s3.endpoint());
        settings.put("bucket", bucket);
        settings.put("access_key", "AKIDTENANT");
        settings.put("secret_key", "SECRET-NEVER-RETURNED");
        return settings;
    }

    UUID createWithBucket(String name, String bucket) {
        String body = as("alice").body(Map.of("name", name, "storage_class", "s3", "storage_settings", s3Settings(bucket)))
                .post("/xhandler/default/api/v1/domains").then().statusCode(201)
                .body("storage_class", equalTo("s3"))
                .body("storage_settings.bucket", equalTo(bucket))
                .body("storage_settings.has_credentials", equalTo(true))
                .body("redirect_to_object_storage", equalTo(true))
                .extract().asString();
        assertFalse(body.contains("SECRET-NEVER-RETURNED") || body.contains("AKIDTENANT"), body);
        UUID id = UUID.fromString(io.restassured.path.json.JsonPath.from(body).getString("id"));
        Api.named(id, name);
        Api.assignRoles("alice", id, Api.INSIDE_OWNER);
        return id;
    }

    @Test
    void a_domains_files_live_in_its_own_bucket_and_downloads_redirect_there() {
        String name = randomDomainName();
        UUID domain = createWithBucket(name, "tenant-a");
        String base = "/xhandler/" + name + "/api/v1";
        // Secrets never come back, in the detail or the list
        String detail = as("alice").get(Api.self(base)).then().statusCode(200).body("storage_class", equalTo("s3")).extract().asString();
        String list = as("alice").queryParam("name", name).get("/xhandler/default/api/v1/domains").then().statusCode(200).extract().asString();
        assertFalse(detail.contains("SECRET-NEVER-RETURNED") || list.contains("SECRET-NEVER-RETURNED"));

        UUID company = companies.verified(domain, "fake");
        UUID document = docs.pending(domain, company, "fake:bill", null).id();
        assertFalse(s3.keys("tenant-a", FileStore.keyOf(domain, "")).isEmpty(), "the document's file is in the domain's bucket");

        // redirect_to_object_storage (on by default): a short-lived link on the bucket
        Response redirected = as("alice").redirects().follow(false).get(base + "/documents/" + document + "/files/xml");
        assertEquals(302, redirected.statusCode());
        String location = redirected.getHeader("Location");
        assertTrue(location.startsWith(s3.endpoint() + "/tenant-a/domain/" + domain + "/") && location.contains("X-Amz-Signature="), location);

        // Off: the API streams it from the bucket
        String job = as("alice").body(Map.of("redirect_to_object_storage", false)).patch(Api.self(base)).then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", job));
        as("alice").get(Api.self(base)).then().body("redirect_to_object_storage", equalTo(false));
        String xml = as("alice").redirects().follow(false).get(base + "/documents/" + document + "/files/xml").then().statusCode(200)
                .extract().asString();
        assertTrue(xml.contains("<Invoice>"), xml);
    }

    @Test
    void a_bucket_that_doesnt_answer_is_refused() {
        as("alice").body(Map.of("name", randomDomainName(), "storage_class", "s3", "storage_settings", s3Settings("no-such-bucket")))
                .post("/xhandler/default/api/v1/domains").then().statusCode(400).body("storage_settings", org.hamcrest.Matchers.notNullValue());
        as("alice").body(Map.of("name", randomDomainName(), "storage_class", "filesystem"))
                .post("/xhandler/default/api/v1/domains").then().statusCode(400).body("storage_settings", org.hamcrest.Matchers.notNullValue());
    }

    @Test
    void migrate_moves_the_files_and_switches_the_domain() {
        String name = randomDomainName();
        UUID domain = createWithBucket(name, "tenant-a");
        String base = "/xhandler/" + name + "/api/v1";
        UUID company = companies.verified(domain, "fake");
        UUID document = docs.pending(domain, company, "fake:bill", null).id();
        String prefix = FileStore.keyOf(domain, "");
        int before = s3.keys("tenant-a", prefix).size();

        // To another bucket: every file is copied, then the domain uses it; the old files stay
        String job = as("alice").body(Map.of("storage_class", "s3", "storage_settings", s3Settings("tenant-b")))
                .post(Api.self(base) + "/migrate").then().statusCode(202).extract().path("task");
        as("alice").get(Api.self(base)).then().body("status", equalTo("migrating"));
        as("alice").body(Map.of("description", "x")).patch(Api.self(base)).then().statusCode(409).body(org.hamcrest.Matchers.containsString("El dominio está migrando sus archivos a otro almacenamiento. Espere a que termine."));
        as("alice").body(Map.of("storage_class", "default")).post(Api.self(base) + "/migrate").then().statusCode(409)
                .body(org.hamcrest.Matchers.containsString("El dominio está migrando sus archivos a otro almacenamiento. Espere a que termine."));
        assertEquals("completed", Api.awaitTask("alice", job));
        as("alice").get(Api.self(base)).then().body("status", equalTo("active")).body("storage_settings.bucket", equalTo("tenant-b"));
        // Every old file was copied; files created meanwhile (a CDR from the worker) went to the target
        assertTrue(s3.keys("tenant-b", prefix).containsAll(s3.keys("tenant-a", prefix)), s3.keys("tenant-b", prefix).toString());
        assertTrue(s3.keys("tenant-a", prefix).size() >= before, "the old files stay, as pulp's");

        // Back to the installation's storage: the domain's bucket is no longer used
        job = as("alice").body(Map.of("storage_class", "default")).post(Api.self(base) + "/migrate").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", job));
        as("alice").get(Api.self(base)).then().body("storage_class", equalTo("default")).body("storage_settings", nullValue());
        String xml = as("alice").redirects().follow(false).get(base + "/documents/" + document + "/files/xml").then().statusCode(200)
                .extract().asString();
        assertTrue(xml.contains("<Invoice>"), "served from the installation's storage: " + xml);
        String key = files.list(prefix).getFirst();
        assertTrue(new String(files.get(key), StandardCharsets.UTF_8).length() > 0);
    }

    @Test
    void a_migration_whose_job_is_gone_is_resumed_by_the_recovery_job() {
        String name = randomDomainName();
        UUID domain = createWithBucket(name, "tenant-a");
        // A pending migration back to the installation's storage whose job failed: only its target slot is left
        QuarkusTransaction.requiringNew().run(() -> {
            em.createNativeQuery("SELECT set_config('app.domain_id', :t, true)").setParameter("t", domain.toString()).getSingleResult();
            em.createNativeStatement("INSERT INTO xhandler.domain_storage (domain_id, slot, storage_class) VALUES (:t, 'target', 'default')")
                    .setParameter("t", domain).execute();
        });
        as("alice").get("/xhandler/default/api/v1/domains/" + name).then().body("status", equalTo("migrating"));

        recovery.run(new JobContext(UUID.randomUUID(), null, RecoveryJob.NAME, 1, new JsonMapper().createObjectNode(), null, () -> false));

        await().atMost(Duration.ofSeconds(30)).until(() -> "active".equals(as("alice").get("/xhandler/default/api/v1/domains/" + name).then().extract().path("status")));
        as("alice").get("/xhandler/default/api/v1/domains/" + name).then().body("storage_class", equalTo("default"));
    }

    @Test
    void the_default_domain_keeps_the_installations_storage() {
        String dave = Api.userId("dave");
        int status = as("olga").body(Map.of("role", "xhandler.domain_owner", "content_object", "/xhandler/default/api/v1/domains/default/"))
                .post("/xhandler/default/api/v1/users/" + dave + "/roles").then().extract().statusCode();
        assertTrue(status == 201 || status == 400, "assigned: " + status);
        as("dave").get("/xhandler/default/api/v1/domains/default").then().statusCode(200).body("storage_class", equalTo("default"));
        as("dave").body(Map.of("storage_class", "s3", "storage_settings", s3Settings("tenant-a"))).post("/xhandler/default/api/v1/domains/default/migrate")
                .then().statusCode(409).body(org.hamcrest.Matchers.containsString("El dominio predeterminado no se puede modificar ni eliminar."));
    }
}
