package com.causa.app;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * End-to-end evaluation runner for scm-agent using offline fake-llm.json scripts.
 * Runs completely without calling real LLMs or touching external GitHub APIs.
 */
@QuarkusTest
class ScmAgentEvalTest {

    @BeforeEach
    void reset() {
        FakeMcpConnector.received.clear();
        FakeMcpConnector.down = false;
    }

    @Test
    void runEvalCase001CodeFixOffline() {
        TestChatModelFactory.model = ScriptedChatModel.fromFakeLlmFile(
                Path.of("src/main/resources/agents/scm-agent/evals/case-001/fake-llm.json"));

        var response = given().contentType(ContentType.JSON)
                .body(new File("src/main/resources/agents/scm-agent/evals/case-001/input.json"))
                .when().post("/api/agents/scm-agent/run");

        System.out.println("\n========== EVAL CASE-001 (CODE FIX) OUTPUT ==========");
        response.prettyPrint();

        response.then().statusCode(200)
                .body("output.change_type", equalTo("CODE"))
                .body("output.validation.verdict", equalTo("VERIFIED"))
                .body("output.validation.action", equalTo("proceed"));
    }

    @Test
    void runEvalCase002ConfigFixOffline() {
        TestChatModelFactory.model = ScriptedChatModel.fromFakeLlmFile(
                Path.of("src/main/resources/agents/scm-agent/evals/case-002/fake-llm.json"));

        var response = given().contentType(ContentType.JSON)
                .body(new File("src/main/resources/agents/scm-agent/evals/case-002/input.json"))
                .when().post("/api/agents/scm-agent/run");

        System.out.println("\n========== EVAL CASE-002 (CONFIG FIX) OUTPUT ==========");
        response.prettyPrint();

        response.then().statusCode(200)
                .body("output.change_type", equalTo("CONFIG"))
                .body("output.validation.verdict", equalTo("VERIFIED"))
                .body("output.validation.action", equalTo("proceed"));
    }
}
