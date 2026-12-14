package com.causa.app;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Proves the agent's mcp.allow_tools / mcp.deny_tools are enforced by causa-app, whatever the model asks for. */
@QuarkusTest
class ToolPermissionsTest {

    private static final String GOOD = "{\"greeting\":\"Hello, Ada! Nice to meet you.\",\"language\":\"en\"}";

    @BeforeEach
    void reset() {
        FakeMcpConnector.received.clear();
        FakeMcpConnector.down = false;
    }

    // ---- raw endpoints: policy without an LLM

    @Test
    void toolInventoryShowsEachToolsDecision() {
        given().when().get("/api/agents/hello-world/tools").then().statusCode(200)
                .body("find { it.tool == 'say_hello' }.allowed", equalTo(true))
                .body("find { it.tool == 'list_greetings' }.allowed", equalTo(true))
                .body("find { it.tool == 'set_greeting' }.allowed", equalTo(false))
                .body("find { it.tool == 'set_greeting' }.reason", containsString("default deny"))
                .body("find { it.tool == 'delete_greeting' }.allowed", equalTo(false))
                .body("find { it.tool == 'delete_greeting' }.reason", containsString("*delete*"));
    }

    @Test
    void allowedToolExecutes() {
        given().contentType(ContentType.JSON).body("{\"server\":\"hello\",\"tool\":\"say_hello\",\"arguments\":{\"name\":\"Ada\"}}")
                .when().post("/api/agents/hello-world/tools/call").then().statusCode(200)
                .body("outcome", equalTo("executed"))
                .body("result", containsString("Ada"));
        assertEquals(1, FakeMcpConnector.received.size());
    }

    @Test
    void unlistedWriteToolIsBlockedAndNeverReachesTheServer() {
        given().contentType(ContentType.JSON).body("{\"server\":\"hello\",\"tool\":\"set_greeting\",\"arguments\":{\"name\":\"x\",\"text\":\"y\"}}")
                .when().post("/api/agents/hello-world/tools/call").then().statusCode(403)
                .body("outcome", equalTo("blocked"))
                .body("reason", containsString("default deny"));
        assertTrue(FakeMcpConnector.received.isEmpty(), "blocked call must not reach the MCP server");
    }

    @Test
    void deniedDestructiveToolIsBlockedAndNeverReachesTheServer() {
        given().contentType(ContentType.JSON).body("{\"server\":\"hello\",\"tool\":\"delete_greeting\",\"arguments\":{\"name\":\"ada\"}}")
                .when().post("/api/agents/hello-world/tools/call").then().statusCode(403)
                .body("reason", containsString("deny_tools"));
        assertTrue(FakeMcpConnector.received.isEmpty());
    }

    @Test
    void scmAgentCannotMergeOrDeleteAndTheModelIsNotOfferedThoseTools() {
        given().contentType(ContentType.JSON)
                .body("{\"server\":\"github\",\"tool\":\"merge_pull_request\",\"arguments\":{\"owner\":\"o\",\"repo\":\"r\",\"pullNumber\":1}}")
                .when().post("/api/agents/scm-agent/tools/call").then().statusCode(403)
                .body("outcome", equalTo("blocked"))
                .body("reason", containsString("deny_tools"));
        given().when().get("/api/agents/scm-agent/tools").then().statusCode(200)
                .body("find { it.tool == 'merge_pull_request' }.allowed", equalTo(false))
                .body("find { it.tool == 'delete_branch' }.allowed", equalTo(false))
                .body("find { it.tool == 'create_pull_request' }.allowed", equalTo(true));
        assertTrue(FakeMcpConnector.received.isEmpty(), "blocked call must not reach the MCP server");
    }

    @Test
    void serverNotEnabledForTheAgentIsBlocked() {
        given().contentType(ContentType.JSON).body("{\"server\":\"other\",\"tool\":\"say_hello\"}")
                .when().post("/api/agents/hello-world/tools/call").then().statusCode(403)
                .body("reason", containsString("not enabled"));
        assertTrue(FakeMcpConnector.received.isEmpty());
    }

    @Test
    void mcpServerDownIs502() {
        FakeMcpConnector.down = true;
        given().contentType(ContentType.JSON).body("{\"server\":\"hello\",\"tool\":\"say_hello\"}")
                .when().post("/api/agents/hello-world/tools/call").then().statusCode(502)
                .body("outcome", equalTo("error"));
        given().when().get("/api/agents/hello-world/tools").then().statusCode(502);
    }

    // ---- through the agent's tool loop: a model that misbehaves

    @Test
    void modelSeesOnlyAllowedTools() {
        ScriptedChatModel model = new ScriptedChatModel(GOOD);
        TestChatModelFactory.model = model;
        runAgent().then().statusCode(200);

        List<String> offered = model.toolNamesOffered.get(0);
        assertEquals(List.of("hello__say_hello", "hello__list_greetings"), offered);
        assertFalse(offered.contains("hello__set_greeting"));
        assertFalse(offered.contains("hello__delete_greeting"));
    }

    @Test
    void allowedToolCallIsExecutedAndResultFedBackToTheModel() {
        ScriptedChatModel model = new ScriptedChatModel(List.of(
                ScriptedChatModel.toolCall("c1", "hello__say_hello", "{\"name\":\"Ada\"}"),
                AiMessage.from(GOOD)));
        TestChatModelFactory.model = model;

        runAgent().then().statusCode(200)
                .body("toolCalls", hasSize(1))
                .body("toolCalls[0].tool", equalTo("say_hello"))
                .body("toolCalls[0].outcome", equalTo("executed"))
                .body("output.language", equalTo("en"));

        assertEquals(List.of("hello.say_hello {\"name\":\"Ada\"}"), FakeMcpConnector.received);
        var toolMsg = (ToolExecutionResultMessage) model.requests.get(1).get(model.requests.get(1).size() - 1);
        assertTrue(toolMsg.text().contains("Hello, Ada!"), toolMsg.text());
    }

    @Test
    void modelAskingForADeniedToolIsBlockedAndToldSo() {
        ScriptedChatModel model = new ScriptedChatModel(List.of(
                ScriptedChatModel.toolCall("c1", "hello__delete_greeting", "{\"name\":\"ada\"}"),
                AiMessage.from(GOOD)));
        TestChatModelFactory.model = model;

        runAgent().then().statusCode(200)
                .body("toolCalls", hasSize(1))
                .body("toolCalls[0].tool", equalTo("delete_greeting"))
                .body("toolCalls[0].outcome", equalTo("blocked"))
                .body("toolCalls[0].reason", containsString("deny_tools"));

        assertTrue(FakeMcpConnector.received.isEmpty(), "denied tool must never reach the MCP server");
        var toolMsg = (ToolExecutionResultMessage) model.requests.get(1).get(model.requests.get(1).size() - 1);
        assertTrue(toolMsg.text().contains("blocked by policy"), toolMsg.text());
    }

    @Test
    void modelAskingForAnUnlistedToolIsBlocked() {
        TestChatModelFactory.model = new ScriptedChatModel(List.of(
                ScriptedChatModel.toolCall("c1", "hello__set_greeting", "{\"name\":\"ada\",\"text\":\"pwned\"}"),
                AiMessage.from(GOOD)));

        runAgent().then().statusCode(200)
                .body("toolCalls[0].outcome", equalTo("blocked"))
                .body("toolCalls[0].reason", containsString("default deny"));
        assertTrue(FakeMcpConnector.received.isEmpty());
    }

    @Test
    void modelInventingAServerOrNameIsBlocked() {
        TestChatModelFactory.model = new ScriptedChatModel(List.of(
                ScriptedChatModel.toolCall("c1", "github__create_issue", "{}"),
                ScriptedChatModel.toolCall("c2", "no_separator", "{}"),
                AiMessage.from(GOOD)));

        runAgent().then().statusCode(200)
                .body("toolCalls", hasSize(2))
                .body("toolCalls[0].outcome", equalTo("blocked"))
                .body("toolCalls[1].outcome", equalTo("blocked"));
        assertTrue(FakeMcpConnector.received.isEmpty());
    }

    @Test
    void maxToolCallsIsEnforcedOnAllowedTools() {
        // limits.max_tool_calls is 3: the 4th allowed call is blocked. max_tool_iterations (3) allows 3 rounds,
        // so use one round with four parallel requests.
        AiMessage fourCalls = AiMessage.from(List.of(
                req("c1"), req("c2"), req("c3"), req("c4")));
        TestChatModelFactory.model = new ScriptedChatModel(List.of(fourCalls, AiMessage.from(GOOD)));

        runAgent().then().statusCode(200)
                .body("toolCalls", hasSize(4))
                .body("toolCalls[2].outcome", equalTo("executed"))
                .body("toolCalls[3].outcome", equalTo("blocked"))
                .body("toolCalls[3].reason", containsString("max_tool_calls"));
        assertEquals(3, FakeMcpConnector.received.size());
    }

    @Test
    void toolLoopThatNeverEndsIsStopped() {
        // max_tool_iterations is 3; a model that keeps asking for tools is cut off with 422.
        TestChatModelFactory.model = new ScriptedChatModel(List.of(
                ScriptedChatModel.toolCall("c1", "hello__list_greetings", "{}")));

        runAgent().then().statusCode(422)
                .body("details[0]", containsString("max_tool_iterations"));
    }

    @Test
    void mcpServerDownDuringARunIsReportedNotHidden() {
        FakeMcpConnector.down = true;
        TestChatModelFactory.model = new ScriptedChatModel(GOOD);
        runAgent().then().statusCode(502).body("error", containsString("MCP server"));
    }

    private static dev.langchain4j.agent.tool.ToolExecutionRequest req(String id) {
        return dev.langchain4j.agent.tool.ToolExecutionRequest.builder()
                .id(id).name("hello__say_hello").arguments("{\"name\":\"Ada\"}").build();
    }

    private static io.restassured.response.Response runAgent() {
        return given().contentType(ContentType.JSON).body("{\"name\":\"Ada\"}")
                .when().post("/api/agents/hello-world/run");
    }
}
