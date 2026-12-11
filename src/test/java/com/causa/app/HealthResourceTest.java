package com.causa.app;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import dev.langchain4j.model.chat.ChatModel;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class HealthResourceTest {

    private static final String GOOD = "{\"greeting\":\"Hello, Ada! Nice to meet you.\",\"language\":\"en\"}";

    @BeforeEach
    void reset() {
        TestChatModelFactory.model = new ScriptedChatModel(GOOD);
        FakeMcpConnector.down = false;
    }

    @Test
    void healthReturnsUpWhenAllComponentsHealthy() {
        given()
                .when().get("/api/health")
                .then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("timestamp", notNullValue())
                .body("components.llm.status", equalTo("UP"))
                .body("components.llm.providers[0].name", equalTo("vertex"))
                .body("components.llm.providers[0].status", equalTo("UP"))
                .body("components.llm.providers[0].type", equalTo("vertex-ai-anthropic"))
                .body("components.llm.providers[0].error", nullValue())
                .body("components.mcp.status", equalTo("UP"))
                .body("components.mcp.servers.find { it.name == 'hello' }.name", equalTo("hello"))
                .body("components.mcp.servers.find { it.name == 'hello' }.status", equalTo("UP"))
                .body("components.mcp.servers.find { it.name == 'hello' }.toolsCount", equalTo(4))
                .body("components.mcp.servers.find { it.name == 'hello' }.tools", hasItem("say_hello"))
                .body("components.mcp.servers.find { it.name == 'hello' }.error", nullValue())
                .body("components.agents.status", equalTo("UP"))
                .body("components.agents.catalog.find { it.name == 'hello-world' }.name", equalTo("hello-world"))
                .body("components.agents.catalog.find { it.name == 'hello-world' }.status", equalTo("UP"))
                .body("components.agents.catalog.find { it.name == 'hello-world' }.version", equalTo("1.0.0"))
                .body("components.agents.catalog.find { it.name == 'hello-world' }.id", nullValue())
                .body("components.agents.catalog.find { it.name == 'hello-world' }.folder", nullValue())
                .body("components.agents.catalog.find { it.name == 'hello-world' }.ready", nullValue())
                .body("components.agents.catalog.find { it.name == 'hello-world' }.error", nullValue());
    }

    @Test
    void healthReturnsDegradedWhenMcpServerDown() {
        FakeMcpConnector.down = true;

        given()
                .when().get("/api/health")
                .then().statusCode(503)
                .body("status", equalTo("DEGRADED"))
                .body("components.llm.status", equalTo("UP"))
                .body("components.mcp.status", equalTo("DOWN"))
                .body("components.mcp.servers.find { it.name == 'hello' }.name", equalTo("hello"))
                .body("components.mcp.servers.find { it.name == 'hello' }.status", equalTo("DOWN"))
                .body("components.mcp.servers.find { it.name == 'hello' }.toolsCount", equalTo(0))
                .body("components.mcp.servers.find { it.name == 'hello' }.error", notNullValue())
                .body("components.agents.status", equalTo("UP"));
    }

    @Test
    void healthReturnsDegradedWhenLlmFails() {
        TestChatModelFactory.model = new ChatModel() {
            @Override
            public dev.langchain4j.model.chat.response.ChatResponse doChat(dev.langchain4j.model.chat.request.ChatRequest chatRequest) {
                throw new RuntimeException("Vertex AI endpoint unreachable");
            }
        };

        given()
                .when().get("/api/health")
                .then().statusCode(503)
                .body("status", equalTo("DEGRADED"))
                .body("components.llm.status", equalTo("DOWN"))
                .body("components.llm.providers[0].name", equalTo("vertex"))
                .body("components.llm.providers[0].status", equalTo("DOWN"))
                .body("components.llm.providers[0].error", containsString("Vertex AI endpoint unreachable"))
                .body("components.mcp.status", equalTo("UP"))
                .body("components.agents.status", equalTo("UP"));
    }
}
