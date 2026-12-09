package com.causa.agent.registry;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTest {

    @Test
    void nullSectionsGetDefaults() {
        Agent agent = new Agent(null, null, null, null);

        assertThat(agent.name()).isEmpty();
        assertThat(agent.description()).isEmpty();
        assertThat(agent.spec().operations()).containsExactly("run");
        assertThat(agent.spec().limits()).isEqualTo(Agent.Limits.defaultLimits());
    }

    @Test
    void limitsReplaceNonPositiveValuesWithDefaults() {
        Agent.Limits limits = new Agent.Limits(0, -1);

        assertThat(limits.timeoutSec()).isEqualTo(300);
        assertThat(limits.maxToolCalls()).isEqualTo(25);
    }

    @Test
    void llmConfigDefaults() {
        Agent.LlmConfig llm = new Agent.LlmConfig(" ", null, null);

        assertThat(llm.ref()).isEqualTo("platform-default");
        assertThat(llm.temperature()).isEqualTo(0.1);
        assertThat(llm.maxTokens()).isEqualTo(4096);
    }

    @Test
    void validationConfigDefaults() {
        Agent.ValidationConfig validation = new Agent.ValidationConfig(null, null, " ");

        assertThat(validation.llm()).isFalse();
        assertThat(validation.rules()).isFalse();
        assertThat(validation.aggregate()).isEqualTo("WEIGHTED_AVERAGE");
    }

    @Test
    void mcpServerPermissionsAreFlattenedDistinctAndImmutable() {
        Agent.McpServerConfig server = new Agent.McpServerConfig("kubernetes", null,
                Map.of("read", List.of("pods_list", "pods_log"), "list", List.of("pods_list")));

        assertThat(server.getAllowedTools()).containsExactlyInAnyOrder("pods_list", "pods_log");
        assertThat(server.isToolAllowed("pods_log")).isTrue();
        assertThat(server.isToolAllowed("secrets_get")).isFalse();
        assertThatThrownBy(() -> server.permissions().put("x", List.of()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void mcpServerWithoutPermissionsAllowsNothing() {
        Agent.McpServerConfig server = new Agent.McpServerConfig("kubernetes", null, null);

        assertThat(server.getAllowedTools()).isEmpty();
        assertThat(server.isToolAllowed("pods_list")).isFalse();
    }

    @Test
    void permissionGroupWithNullToolListIsTreatedAsEmpty() {
        Map<String, List<String>> permissions = new java.util.HashMap<>();
        permissions.put("read", null);

        Agent.McpServerConfig server = new Agent.McpServerConfig("kubernetes", null, permissions);

        assertThat(server.getAllowedTools()).isEmpty();
    }
}
