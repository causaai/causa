package com.causa.app;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class HelloWorldAgentTest {

    private static final String GOOD = "{\"greeting\":\"Hello, Ada! Nice to meet you.\",\"language\":\"en\"}";

    @BeforeEach
    void reset() {
        TestChatModelFactory.model = new ScriptedChatModel(GOOD);
        FakeMcpConnector.received.clear();
        FakeMcpConnector.down = false;
    }

    @Test
    void helloWorldAgentIsReadyAtStartup() {
        given().when().get("/api/agents").then().statusCode(200)
                .body("'hello-world'.ready", equalTo(true))
                .body("'hello-world'.id", equalTo("hello-world"))
                .body("'hello-world'.version", equalTo("1.0.0"));
    }

    @Test
    void runsAndReturnsValidatedOutput() {
        // the greeter is expected to fetch its greeting with the tool; the ruleset checks that it did
        ScriptedChatModel model = new ScriptedChatModel(java.util.List.of(
                ScriptedChatModel.toolCall("c1", "hello__say_hello", "{\"name\":\"Ada\"}"),
                dev.langchain4j.data.message.AiMessage.from(GOOD)));
        TestChatModelFactory.model = model;

        given().contentType(ContentType.JSON).body("{\"name\":\"Ada\"}")
                .when().post("/api/agents/hello-world/run")
                .then().statusCode(200)
                .body("agentId", equalTo("hello-world"))
                .body("output.greeting", containsString("Ada"))
                .body("output.language", equalTo("en"))
                .body("output.validation.verdict", equalTo("VERIFIED"))
                .body("output.validation.evidences.find { it.rule == 'used-hello-tool' }.status", equalTo("passed"))
                .body("attempts", equalTo(1))
                .body("validation.verdict", equalTo("VERIFIED"));

        var messages = model.requests.get(0);
        String system = ((SystemMessage) messages.get(0)).text();
        String user = ((UserMessage) messages.get(1)).singleText();
        assertTrue(system.contains("friendly greeter"), system);
        assertTrue(system.contains("# Skill: greeting"), "skill text is part of the system prompt");
        assertTrue(!system.contains("---"), "frontmatter must be stripped");
        assertTrue(user.contains("Name: Ada"), user);
        assertTrue(user.contains("Language: en"), "schema default applied: " + user);
        assertTrue(user.contains("Additional request: (none)"), "schema default applied: " + user);
    }

    @Test
    void invalidModelOutputIsCorrectedOnce() {
        ScriptedChatModel model = new ScriptedChatModel("{\"greeting\":\"\"}", "```json\n" + GOOD + "\n```");
        TestChatModelFactory.model = model;

        given().contentType(ContentType.JSON).body("{\"name\":\"Ada\"}")
                .when().post("/api/agents/hello-world/run")
                .then().statusCode(200)
                .body("attempts", equalTo(2))
                .body("output.language", equalTo("en"));

        assertEquals(2, model.requests.size());
        String retry = ((UserMessage) model.requests.get(1).get(3)).singleText();
        assertTrue(retry.contains("failed validation"), retry);
    }

    @Test
    void persistentlyInvalidOutputIsRejected() {
        TestChatModelFactory.model = new ScriptedChatModel("not json at all");

        given().contentType(ContentType.JSON).body("{\"name\":\"Ada\"}")
                .when().post("/api/agents/hello-world/run")
                .then().statusCode(422)
                .body("error", containsString("failed validation"))
                .body("details", hasItem(containsString("not valid JSON")));
    }

    @Test
    void invalidInputIsRejectedBeforeCallingTheModel() {
        ScriptedChatModel model = new ScriptedChatModel(GOOD);
        TestChatModelFactory.model = model;

        given().contentType(ContentType.JSON).body("{\"language\":\"en\"}")
                .when().post("/api/agents/hello-world/run")
                .then().statusCode(400)
                .body("details", hasItem(containsString("name")));
        assertEquals(0, model.requests.size());
    }

    @Test
    void unknownAgentIs404() {
        given().contentType(ContentType.JSON).body("{}")
                .when().post("/api/agents/nope/run")
                .then().statusCode(404);
    }

    @Test
    void reloadKeepsAgentReady() {
        given().when().post("/api/agents/reload").then().statusCode(200)
                .body("'hello-world'.ready", equalTo(true));
    }

    @Test
    void outputWithValidationReportAndEvidencesIsValid() {
        String outputWithReport = """
                {
                  "greeting": "Hello, Ada! Nice to meet you.",
                  "language": "en",
                  "validation": {
                    "verdict": "VERIFIED",
                    "score": 1.0,
                    "action": "proceed",
                    "evidences": [
                      {
                        "ruleset": "greeting",
                        "rule": "used-hello-tool",
                        "kind": "required",
                        "status": "passed",
                        "detail": "1 executed call(s) to hello.say_hello"
                      }
                    ]
                  }
                }
                """;
        ScriptedChatModel model = new ScriptedChatModel(java.util.List.of(
                ScriptedChatModel.toolCall("c1", "hello__say_hello", "{\"name\":\"Ada\"}"),
                dev.langchain4j.data.message.AiMessage.from(outputWithReport)));
        TestChatModelFactory.model = model;

        given().contentType(ContentType.JSON).body("{\"name\":\"Ada\"}")
                .when().post("/api/agents/hello-world/run")
                .then().statusCode(200)
                .body("output.greeting", containsString("Ada"))
                .body("output.validation.verdict", equalTo("VERIFIED"))
                .body("output.validation.evidences[0].rule", equalTo("used-hello-tool"));
    }
}
