package com.causa.agent.mcp;

import com.causa.agent.FakeMcpServer;
import com.causa.agent.TestConfig;
import com.causa.agent.registry.Agent;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.service.tool.ToolProvider;
import dev.langchain4j.service.tool.ToolProviderRequest;
import dev.langchain4j.service.tool.ToolProviderResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpToolProviderFactoryTest {

    private static final String TOKEN_PROPERTY = "MCP_TEST_TOKEN";

    private FakeMcpServer server;
    private McpToolProviderFactory factory;

    @AfterEach
    void tearDown() {
        System.clearProperty(TOKEN_PROPERTY);
        if (factory != null) {
            factory.close();
        }
        if (server != null) {
            server.close();
        }
    }

    private McpToolProviderFactory factoryFor(FakeMcpServer fake) {
        server = fake;
        factory = new McpToolProviderFactory(new TestConfig().mcpServer("kubernetes", fake.url()).build());
        return factory;
    }

    private static Agent.McpServerConfig server(String credentialRef, String... allowed) {
        return new Agent.McpServerConfig("kubernetes", credentialRef, Map.of("read", List.of(allowed)));
    }

    private static ToolProviderResult tools(ToolProvider provider) {
        return provider.provideTools(new ToolProviderRequest("memory", UserMessage.from("go")));
    }

    private static List<String> names(ToolProviderResult result) {
        return result.tools().keySet().stream().map(s -> s.name()).sorted().collect(Collectors.toList());
    }

    @Test
    void noServersMeansNoProvider() {
        factory = new McpToolProviderFactory(new TestConfig().build());

        assertThat(factory.create(null)).isEmpty();
        assertThat(factory.create(List.of())).isEmpty();
    }

    @Test
    void agentSeesOnlyThePermittedTools() {
        ToolProvider provider = factoryFor(new FakeMcpServer("pods_list", "pods_log", "secrets_get"))
                .create(List.of(server(null, "pods_list", "pods_log"))).orElseThrow();

        assertThat(names(tools(provider))).containsExactly("pods_list", "pods_log");
    }

    @Test
    void aServerWithNoPermissionsExposesNoTools() {
        ToolProvider provider = factoryFor(new FakeMcpServer("pods_list", "secrets_get"))
                .create(List.of(new Agent.McpServerConfig("kubernetes", null, null))).orElseThrow();

        assertThat(names(tools(provider))).isEmpty();
    }

    @Test
    void permittedToolCanBeExecuted() {
        ToolProvider provider = factoryFor(new FakeMcpServer("pods_list"))
                .create(List.of(server(null, "pods_list"))).orElseThrow();
        ToolProviderResult result = tools(provider);

        String text = result.toolExecutorByName("pods_list").execute(
                ToolExecutionRequest.builder().id("1").name("pods_list").arguments("{}").build(), "memory");

        assertThat(text).contains("result-of-pods_list");
        assertThat(server.toolCallsMade()).containsExactly("pods_list");
    }

    @Test
    void aToolThatIsNotPermittedHasNoExecutor() {
        ToolProvider provider = factoryFor(new FakeMcpServer("pods_list", "secrets_get"))
                .create(List.of(server(null, "pods_list"))).orElseThrow();
        ToolProviderResult result = tools(provider);

        assertThat(result.toolExecutorByName("secrets_get")).isNull();
        assertThat(server.toolCallsMade()).isEmpty();
    }

    @Test
    void bearerTokenFromCredentialRefIsSentToTheServer() {
        System.setProperty(TOKEN_PROPERTY, "tok-123");
        ToolProvider provider = factoryFor(new FakeMcpServer("pods_list"))
                .create(List.of(server(TOKEN_PROPERTY, "pods_list"))).orElseThrow();

        tools(provider);

        assertThat(server.calls()).isNotEmpty().allSatisfy(c -> assertThat(c.authorization()).isEqualTo("Bearer tok-123"));
    }

    @Test
    void noCredentialRefSendsNoAuthorizationHeader() {
        ToolProvider provider = factoryFor(new FakeMcpServer("pods_list"))
                .create(List.of(server(null, "pods_list"))).orElseThrow();

        tools(provider);

        assertThat(server.calls()).isNotEmpty().allSatisfy(c -> assertThat(c.authorization()).isNull());
    }

    @Test
    void unsetCredentialFailsWithoutRevealingAnything() {
        McpToolProviderFactory f = factoryFor(new FakeMcpServer("pods_list"));

        assertThatThrownBy(() -> f.create(List.of(server("MCP_TOKEN_NOT_SET_ANYWHERE", "pods_list"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Credential 'MCP_TOKEN_NOT_SET_ANYWHERE' is not set");
    }

    @Test
    void serverWithoutConfiguredUrlFails() {
        factory = new McpToolProviderFactory(new TestConfig().build());

        assertThatThrownBy(() -> factory.create(List.of(server(null, "pods_list"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("causa.agent.mcp.kubernetes.url");
    }

    @Test
    void closeIsSafeToCallTwice() {
        factoryFor(new FakeMcpServer("pods_list")).create(List.of(server(null, "pods_list")));

        factory.close();
        factory.close();
    }
}
