package com.causa.app;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** hello-world's rulesets/greeting.yml, enforced on real /run calls with a scripted model. */
@QuarkusTest
class RulesetValidationTest {

    private static final String ADA = "{\"greeting\":\"Hello, Ada! Nice to meet you.\",\"language\":\"en\"}";
    private static final String BOB = "{\"greeting\":\"Hello, Bob!\",\"language\":\"en\"}";

    @BeforeEach
    void reset() {
        FakeMcpConnector.received.clear();
        FakeMcpConnector.down = false;
    }

    private static AiMessage sayHello(String name) {
        return ScriptedChatModel.toolCall("c1", "hello__say_hello", "{\"name\":\"" + name + "\"}");
    }

    private static Response run(String name) {
        return given().contentType(ContentType.JSON).body("{\"name\":\"" + name + "\"}")
                .when().post("/api/agents/hello-world/run");
    }

    @Test
    void groundedAnswerIsVerifiedWithPerRuleResults() {
        TestChatModelFactory.model = new ScriptedChatModel(List.of(sayHello("Ada"), AiMessage.from(ADA)));

        run("Ada").then().statusCode(200)
                .body("attempts", equalTo(1))
                .body("validation.verdict", equalTo("VERIFIED"))
                .body("validation.score", equalTo(1.0f))
                .body("validation.action", equalTo("proceed"))
                .body("validation.rules.find { it.rule == 'used-hello-tool' }.status", equalTo("passed"))
                .body("validation.rules.find { it.rule == 'mentions-name' }.status", equalTo("passed"))
                .body("validation.rules.find { it.rule == 'no-write-tool-executed' }.kind", equalTo("exclusion"));
    }

    @Test
    void answerThatNeverFetchedTheEvidenceIsInconclusiveAndAsksForOneCorrection() {
        ScriptedChatModel model = new ScriptedChatModel(ADA); // never calls the tool, even when told
        TestChatModelFactory.model = model;

        run("Ada").then().statusCode(200) // gate: on_inconclusive = draft -> returned, flagged
                .body("attempts", equalTo(2))
                .body("validation.verdict", equalTo("INCONCLUSIVE"))
                .body("validation.action", equalTo("draft"))
                .body("validation.rules.find { it.rule == 'used-hello-tool' }.status", equalTo("no_evidence"));

        String correction = ((UserMessage) model.requests.get(1).get(3)).singleText();
        assertTrue(correction.contains("used-hello-tool") && correction.contains("no_evidence"), correction);
    }

    @Test
    void correctionCanFixTheVerdict() {
        // first answer skips the tool; after the correction the model calls it and answers again
        TestChatModelFactory.model = new ScriptedChatModel(List.of(
                AiMessage.from(ADA), sayHello("Ada"), AiMessage.from(ADA)));

        run("Ada").then().statusCode(200)
                .body("attempts", equalTo(2))
                .body("validation.verdict", equalTo("VERIFIED"));
    }

    @Test
    void evidenceThatContradictsTheAnswerIsBlockedWith422() {
        // the (fake) tool always greets Ada, but the person asked for is Bob: the tool result does not match
        TestChatModelFactory.model = new ScriptedChatModel(List.of(sayHello("Bob"), AiMessage.from(BOB)));

        run("Bob").then().statusCode(422)
                .body("error", containsString("failed validation"))
                .body("details", hasItem(containsString("ruleset verdict UNSUPPORTED")))
                .body("details", hasItem(containsString("used-hello-tool")));
    }

    @Test
    void answerForTheWrongPersonIsBlockedWith422() {
        TestChatModelFactory.model = new ScriptedChatModel(List.of(sayHello("Ada"), AiMessage.from(BOB)));

        run("Ada").then().statusCode(422)
                .body("details", hasItem(containsString("mentions-name")));
    }

    @Test
    void validationIsOnlyRunAfterTheOutputSchemaPasses() {
        ScriptedChatModel model = new ScriptedChatModel("{\"greeting\":\"\"}");
        TestChatModelFactory.model = model;

        run("Ada").then().statusCode(422)
                .body("details", hasItem(containsString("greeting")));
        assertEquals(2, model.requests.size());
    }
}
