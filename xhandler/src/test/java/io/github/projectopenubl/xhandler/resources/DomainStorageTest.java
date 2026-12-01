package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.randomDomainName;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.files.FakeS3;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;

/** Per-domain storage (pulp's FileSystem, S3 and Azure backends), migrate and redirect to object storage (DESIGN.md §6). */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class DomainStorageTest {

    /** Azurite's well-known development account. */
    static final String AZURITE_ACCOUNT = "devstoreaccount1";
    static final String AZURITE_KEY = "Eby8vdM02xNOcqFlqUwJPLlmEtlCDXJ1OUzFT50uSRZ6IFsuFq2UVErCz4I6tq/K1SZFPTOtr/KBHBeksoGMGw==";

    static final String DOMAINS = "/xhandler/default/api/v1/domains";

    @Inject
    TestCompanies companies;

    @Inject
    TestDocuments docs;

    @Inject
    FileStore files;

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
        settings.put("endpoint_url", s3.endpoint());
        settings.put("bucket_name", bucket);
        settings.put("access_key", "AKIDTENANT");
        settings.put("secret_key", "SECRET-NEVER-RETURNED");
        return settings;
    }

    UUID create(String name, String storageClass, Map<String, Object> settings) {
        String href = as("alice").body(Map.of("name", name, "storage_class", storageClass, "storage_settings", settings))
                .post(DOMAINS).then().statusCode(201).extract().path("xh_href");
        UUID id = Api.idOfHref(href);
        Api.named(id, name);
        Api.assignRoles("alice", id, Api.INSIDE_OWNER);
        return id;
    }

    @Test
    void s3_settings_are_pulps_and_secrets_never_come_back() {
        String name = randomDomainName();
        String body = as("alice").body(Map.of("name", name, "storage_class", "xhandler.storage.S3", "storage_settings", s3Settings("tenant-a")))
                .post(DOMAINS).then().statusCode(201)
                .body("storage_class", equalTo("xhandler.storage.S3"))
                .body("storage_settings.bucket_name", equalTo("tenant-a"))
                .body("storage_settings.endpoint_url", equalTo(s3.endpoint()))
                .body("storage_settings.querystring_expire", equalTo(3600))
                .body("storage_settings.hidden_fields.name", contains("access_key", "secret_key"))
                .body("storage_settings.hidden_fields.is_set", contains(true, true))
                .extract().asString();
        assertFalse(body.contains("SECRET-NEVER-RETURNED") || body.contains("AKIDTENANT"), body);
        UUID domain = Api.idOfHref(io.restassured.path.json.JsonPath.from(body).getString("xh_href"));
        Api.named(domain, name);
        Api.assignRoles("alice", domain, Api.INSIDE_OWNER);
        String list = as("alice").queryParam("name", name).get(DOMAINS).then().statusCode(200).extract().asString();
        assertFalse(list.contains("SECRET-NEVER-RETURNED"), list);

        // pulp's merge: the same class updates only what is sent; the keys stay
        String task = as("alice").body(Map.of("storage_settings", Map.of("querystring_expire", 60))).patch(Api.domainHref(domain))
                .then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", task));
        as("alice").get(Api.domainHref(domain)).then().body("storage_settings.querystring_expire", equalTo(60))
                .body("storage_settings.bucket_name", equalTo("tenant-a")).body("storage_settings.hidden_fields.is_set", contains(true, true));

        // pulp's validation: required settings, unknown ones, a bucket that doesn't answer, an unknown class
        as("alice").body(Map.of("name", randomDomainName(), "storage_class", "xhandler.storage.S3", "storage_settings", Map.of("bucket_name", "x")))
                .post(DOMAINS).then().statusCode(400).body("storage_settings", org.hamcrest.Matchers.notNullValue());
        Map<String, Object> extra = new LinkedHashMap<>(s3Settings("tenant-a"));
        extra.put("gzip", true);
        as("alice").body(Map.of("name", randomDomainName(), "storage_class", "xhandler.storage.S3", "storage_settings", extra))
                .post(DOMAINS).then().statusCode(400).body("storage_settings[0]", org.hamcrest.Matchers.containsString("gzip"));
        as("alice").body(Map.of("name", randomDomainName(), "storage_class", "xhandler.storage.S3", "storage_settings", s3Settings("no-such-bucket")))
                .post(DOMAINS).then().statusCode(400).body("storage_settings", org.hamcrest.Matchers.notNullValue());
        as("alice").body(Map.of("name", randomDomainName(), "storage_class", "xhandler.storage.Google", "storage_settings", Map.of()))
                .post(DOMAINS).then().statusCode(400).body("storage_class", org.hamcrest.Matchers.notNullValue());
    }

    @Test
    void a_domains_files_live_in_its_own_bucket_and_downloads_redirect_there() {
        String name = randomDomainName();
        UUID domain = create(name, "xhandler.storage.S3", s3Settings("tenant-a"));
        String base = "/xhandler/" + name + "/api/v1";
        UUID company = companies.verified(domain, "fake");
        UUID document = docs.pending(domain, company, "fake:bill", null).id();
        assertFalse(s3.keys("tenant-a", FileStore.keyOf(domain, "")).isEmpty(), "the document's file is in the domain's bucket");

        // redirect_to_object_storage (on by default): a short-lived link on the bucket
        Response redirected = as("alice").redirects().follow(false).get(base + "/documents/" + document + "/files/xml");
        assertEquals(302, redirected.statusCode());
        String location = redirected.getHeader("Location");
        assertTrue(location.startsWith(s3.endpoint() + "/tenant-a/domain/" + domain + "/") && location.contains("X-Amz-Signature="), location);

        // Off: the API streams it from the bucket
        String task = as("alice").body(Map.of("redirect_to_object_storage", false)).patch(Api.domainHref(domain)).then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", task));
        String xml = as("alice").redirects().follow(false).get(base + "/documents/" + document + "/files/xml").then().statusCode(200)
                .extract().asString();
        assertTrue(xml.contains("<Invoice>"), xml);
    }

    @Test
    void a_filesystem_domain_keeps_its_files_in_its_location() throws Exception {
        Path location = Files.createTempDirectory("xh-domain-");
        String name = randomDomainName();
        UUID domain = create(name, "xhandler.storage.FileSystem", Map.of("location", location.toString()));
        as("alice").get(Api.domainHref(domain)).then().body("storage_settings.location", equalTo(location.toString()))
                .body("storage_settings.base_url", equalTo(""));
        UUID company = companies.verified(domain, "fake");
        docs.pending(domain, company, "fake:bill", null);
        try (var stream = Files.walk(location.resolve("domain").resolve(domain.toString()))) {
            assertTrue(stream.anyMatch(Files::isRegularFile), "the document's file is in the domain's location");
        }
    }

    @Test
    void an_azure_domain_keeps_its_files_in_its_container() throws Exception {
        try (GenericContainer<?> azurite = new GenericContainer<>("mcr.microsoft.com/azure-storage/azurite:3.34.0")
                .withCommand("azurite-blob", "--blobHost", "0.0.0.0", "--skipApiVersionCheck").withExposedPorts(10000)
                // The port opens before the blob service answers
                .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forLogMessage(".*successfully listens on.*", 1))) {
            azurite.start();
            String endpoint = "http://" + azurite.getHost() + ":" + azurite.getMappedPort(10000) + "/" + AZURITE_ACCOUNT;
            new io.github.projectopenubl.xhandler.files.AzureFileStore(new io.github.projectopenubl.xhandler.files.AzureFileStore.Settings(endpoint,
                    AZURITE_ACCOUNT, AZURITE_KEY, "tenant", java.time.Duration.ofMinutes(5), java.time.Duration.ofSeconds(10)),
                    HttpClient.newHttpClient()).createContainer();
            Map<String, Object> settings = new LinkedHashMap<>();
            settings.put("account_name", AZURITE_ACCOUNT);
            settings.put("account_key", AZURITE_KEY);
            settings.put("azure_container", "tenant");
            settings.put("connection_string", "DefaultEndpointsProtocol=http;AccountName=" + AZURITE_ACCOUNT + ";AccountKey=" + AZURITE_KEY
                    + ";BlobEndpoint=" + endpoint + ";");
            String name = randomDomainName();
            UUID domain = create(name, "xhandler.storage.Azure", settings);
            as("alice").get(Api.domainHref(domain)).then().body("storage_settings.azure_container", equalTo("tenant"))
                    .body("storage_settings.hidden_fields.name", contains("account_name", "account_key", "connection_string"));
            UUID company = companies.verified(domain, "fake");
            UUID document = docs.pending(domain, company, "fake:bill", null).id();
            assertFalse(files.list(FileStore.keyOf(domain, "")).isEmpty(), "the document's file is in the container");
            // A SAS link that Azure honours
            Response redirected = as("alice").redirects().follow(false).get("/xhandler/" + name + "/api/v1/documents/" + document + "/files/xml");
            assertEquals(302, redirected.statusCode());
            HttpResponse<String> blob = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(redirected.getHeader("Location"))).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, blob.statusCode(), blob.body());
            assertTrue(blob.body().contains("<Invoice>"), blob.body());
            // Wrong keys are refused when the backend is tried
            settings.put("account_key", java.util.Base64.getEncoder().encodeToString("wrong".getBytes()));
            settings.put("connection_string", "BlobEndpoint=" + endpoint + ";");
            as("alice").body(Map.of("name", randomDomainName(), "storage_class", "xhandler.storage.Azure", "storage_settings", settings))
                    .post(DOMAINS).then().statusCode(400).body("storage_settings", org.hamcrest.Matchers.notNullValue());
        }
    }

    @Test
    void migrate_moves_the_request_domains_files_and_switches_it() throws Exception {
        String name = randomDomainName();
        UUID domain = create(name, "xhandler.storage.S3", s3Settings("tenant-a"));
        String base = "/xhandler/" + name + "/api/v1";
        UUID company = companies.verified(domain, "fake");
        UUID document = docs.pending(domain, company, "fake:bill", null).id();
        String prefix = FileStore.keyOf(domain, "");
        int before = s3.keys("tenant-a", prefix).size();

        // pulp's POST …/domains/migrate/ on the request's domain: copies every file, then the domain uses the new storage
        String task = as("alice").body(Map.of("storage_class", "xhandler.storage.S3", "storage_settings", s3Settings("tenant-b")))
                .post(base + "/domains/migrate").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", task));
        as("alice").get(Api.domainHref(domain)).then().body("storage_settings.bucket_name", equalTo("tenant-b"));
        assertTrue(s3.keys("tenant-b", prefix).containsAll(s3.keys("tenant-a", prefix)), s3.keys("tenant-b", prefix).toString());
        assertTrue(s3.keys("tenant-a", prefix).size() >= before, "the old files stay, as pulp's");

        // To a directory
        Path location = Files.createTempDirectory("xh-migrate-");
        task = as("alice").body(Map.of("storage_class", "xhandler.storage.FileSystem", "storage_settings", Map.of("location", location.toString())))
                .post(base + "/domains/migrate").then().statusCode(202).extract().path("task");
        assertEquals("completed", Api.awaitTask("alice", task));
        as("alice").get(Api.domainHref(domain)).then().body("storage_class", equalTo("xhandler.storage.FileSystem"));
        String xml = as("alice").redirects().follow(false).get(base + "/documents/" + document + "/files/xml").then().statusCode(200)
                .extract().asString();
        assertTrue(xml.contains("<Invoice>"), "served from the new storage: " + xml);
        List<String> keys = files.list(prefix);
        assertFalse(keys.isEmpty());
    }
}
