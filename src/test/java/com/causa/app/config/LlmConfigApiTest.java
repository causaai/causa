package com.causa.app.config;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Calls the real endpoints on a running test app, with the in-memory repository behind them.
 */
@QuarkusTest
class LlmConfigApiTest {

    private static final String BASE = "/api/v1/configs/llm";

    private static String body(boolean active) {
        return """
            {"url":"https://api.example.com","models":["model-a"],"temperature":0.2,
             "max_tokens":1000,"timeout_ms":30000,"is_active":%s,
             "auth_config":{"authType":"API_KEY","apiKey":"sk-secret-xyz"}}
            """.formatted(active);
    }

    /** Empties the store between tests. The active provider can't be deleted, so it is deactivated first. */
    @BeforeEach
    void clean() {
        java.util.List<String> providers = given().when().get(BASE).then().extract().jsonPath().getList("provider");
        for (String p : providers) {
            given().contentType(ContentType.JSON).body(body(false)).when().put(BASE + "/" + p).then().statusCode(200);
            given().when().delete(BASE + "/" + p).then().statusCode(204);
        }
    }

    @Test
    void listIsEmptyAtStart() {
        given().when().get(BASE).then().statusCode(200).body("$", hasSize(0));
    }

    @Test
    void putThenGetReturnsTheConfigWithTheKeyMasked() {
        given().contentType(ContentType.JSON).body(body(true))
                .when().put(BASE + "/vertex_ai")
                .then().statusCode(200)
                .body("provider", equalTo("VERTEX_AI"))
                .body("id", startsWith("llm_cnf_"))
                .body("is_active", equalTo(true))
                .body("max_tokens", equalTo(1000))
                .body("auth_config.apiKey", equalTo("********"));

        given().when().get(BASE).then().statusCode(200)
                .body("$", hasSize(1))
                .body("[0].provider", equalTo("VERTEX_AI"))
                .body("[0].auth_config.apiKey", equalTo("********"))
                .body("[0].models[0]", equalTo("model-a"));
    }

    @Test
    void theSecretNeverAppearsInAResponse() {
        String response = given().contentType(ContentType.JSON).body(body(true))
                .when().put(BASE + "/anthropic").then().statusCode(200).extract().asString();
        org.junit.jupiter.api.Assertions.assertFalse(response.contains("sk-secret-xyz"));
        org.junit.jupiter.api.Assertions.assertFalse(
                given().when().get(BASE).asString().contains("sk-secret-xyz"));
    }

    @Test
    void deleteRemovesAnInactiveProviderAndReturns204() {
        given().contentType(ContentType.JSON).body(body(true)).when().put(BASE + "/anthropic").then().statusCode(200);
        given().contentType(ContentType.JSON).body(body(true)).when().put(BASE + "/vertex_ai").then().statusCode(200);

        given().when().delete(BASE + "/anthropic").then().statusCode(204);

        given().when().get(BASE).then().body("$", hasSize(1)).body("[0].provider", equalTo("VERTEX_AI"));
    }

    @Test
    void onlyOneProviderStaysActive() {
        given().contentType(ContentType.JSON).body(body(true)).when().put(BASE + "/anthropic").then().statusCode(200);
        given().contentType(ContentType.JSON).body(body(true)).when().put(BASE + "/vertex_ai").then().statusCode(200);

        given().when().get(BASE).then()
                .body("find { it.provider == 'ANTHROPIC' }.is_active", equalTo(false))
                .body("find { it.provider == 'VERTEX_AI' }.is_active", equalTo(true));
    }

    @Test
    void deletingTheActiveProviderIsRejected() {
        given().contentType(ContentType.JSON).body(body(true)).when().put(BASE + "/anthropic").then().statusCode(200);

        given().when().delete(BASE + "/anthropic").then().statusCode(400)
                .body("error", equalTo("Configuration Error"))
                .body("message", containsString("currently active"));
        given().when().get(BASE).then().body("$", hasSize(1));
    }

    @Test
    void unknownProviderIsRejectedWithAnErrorBody() {
        given().contentType(ContentType.JSON).body(body(true)).when().put(BASE + "/openai")
                .then().statusCode(400)
                .body("status", equalTo(400))
                .body("message", containsString("Unknown LLM provider"));
    }

    @Test
    void missingApiKeyIsRejected() {
        String noKey = """
            {"url":"https://api.example.com","models":["m"],"is_active":true,
             "auth_config":{"authType":"API_KEY"}}
            """;
        given().contentType(ContentType.JSON).body(noKey).when().put(BASE + "/anthropic")
                .then().statusCode(400)
                .body("message", not(equalTo(null)))
                .body("message", containsString("apiKey"));
    }

    @Test
    void deletingAnUnknownProviderIsRejected() {
        given().when().delete(BASE + "/bob").then().statusCode(400)
                .body("message", containsString("No LLM config found"));
    }
}
