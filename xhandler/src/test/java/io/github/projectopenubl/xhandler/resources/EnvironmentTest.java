package io.github.projectopenubl.xhandler.resources;

import static io.github.projectopenubl.xhandler.Api.nameOf;

import static io.github.projectopenubl.xhandler.Api.as;
import static io.github.projectopenubl.xhandler.Api.createCompany;
import static io.github.projectopenubl.xhandler.Api.randomRuc;
import static io.github.projectopenubl.xhandler.Api.domainOf;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;

import io.github.projectopenubl.xhandler.xml.EngineStub;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Sandbox first, beta on request, production only once verified (DESIGN.md §6, §26.2). */
@QuarkusTest
@QuarkusTestResource(EngineStub.class)
class EnvironmentTest {

    @AfterEach
    void tearDown() {
        EngineStub.reset();
    }

    @Test
    void companies_start_on_the_fake_and_move_to_beta() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);
        String path = "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company;
        as("alice").get(path).then().statusCode(200).body("sunat_env", equalTo("fake"));

        as("alice").body(Map.of("sunat_env", "beta")).post(path + "/environment").then().statusCode(200)
                .body("sunat_env", equalTo("beta"));
        as("alice").get(path + "/series").then().statusCode(200).body("serie", hasItem("F001"))
                .body("sunat_env", hasItem("beta"));
        // Production needs a verified RUC, a certificate and SOL credentials
        as("alice").body(Map.of("sunat_env", "production")).post(path + "/environment").then().statusCode(409)
                .body(org.hamcrest.Matchers.containsString("Verifique el RUC"));
    }

    @Test
    void a_sol_login_verifies_the_ruc() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);
        String path = "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company;

        as("alice").post(path + "/verify").then().statusCode(409);
        as("alice").body(Map.of("username", "20000000001USER", "password", "x")).put(path + "/credentials/sol").then().statusCode(200);
        as("alice").post(path + "/verify").then().statusCode(400).body(org.hamcrest.Matchers.containsString("El usuario SOL debe empezar con el RUC de la empresa."));

        as("alice").body(Map.of("username", ruc + "USER", "password", "bad")).put(path + "/credentials/sol").then().statusCode(200);
        EngineStub.on("/v1/status-cdr", body ->
                EngineStub.Reply.ok("{\"status\":\"unknown\",\"code\":\"0102\",\"description\":\"Usuario o contraseña incorrectos\",\"cdr_zip\":null}"));
        as("alice").post(path + "/verify").then().statusCode(400).body(org.hamcrest.Matchers.containsString("SUNAT rechazó el usuario SOL:"));

        EngineStub.reset();
        as("alice").post(path + "/verify").then().statusCode(200).body("ruc_verified_at", notNullValue());
    }

    @Test
    void failed_verifications_are_rate_limited_per_ruc() {
        UUID domain = domainOf("alice");
        String ruc = randomRuc();
        UUID company = createCompany("alice", domain, ruc);
        String path = "/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company;
        as("alice").body(Map.of("username", ruc + "USER", "password", "guess")).put(path + "/credentials/sol").then().statusCode(200);
        EngineStub.on("/v1/status-cdr", body ->
                EngineStub.Reply.ok("{\"status\":\"unknown\",\"code\":\"0102\",\"description\":\"Usuario o contraseña incorrectos\",\"cdr_zip\":null}"));
        for (int i = 0; i < 5; i++) {
            as("alice").post(path + "/verify").then().statusCode(400);
        }
        as("alice").post(path + "/verify").then().statusCode(429).body(org.hamcrest.Matchers.containsString("Demasiados intentos fallidos de verificación para este RUC. Intente en una hora."));
    }

    @Test
    void settings_change_the_emit_defaults() {
        UUID domain = domainOf("alice");
        UUID company = createCompany("alice", domain, randomRuc());
        as("alice").body(Map.of("delivered_on_emit_default", false, "email", "facturas@example.com"))
                .put("/xhandler/" + nameOf(domain) + "/api/v1/companies/" + company + "/settings").then().statusCode(200)
                .body("delivered_on_emit_default", equalTo(false))
                .body("email", equalTo("facturas@example.com"));
    }
}
