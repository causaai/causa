package com.causa.agent;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.agent.registry.Agent;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RunnableAgentTest {

    @Test
    void shouldExecuteAgentAndReturnResult() {
        Agent.Metadata metadata = new Agent.Metadata("diagnosis", "Diagnoses runtime issues");
        Agent.Prompts prompts = new Agent.Prompts("prompts/system.md", "prompts/task.md");
        Agent.LlmConfig llm = new Agent.LlmConfig("platform-default", 0.1, 4096);
        Agent.ValidationConfig validation = new Agent.ValidationConfig(true, true, "WEIGHTED_AVERAGE");

        Agent.Spec spec = new Agent.Spec(
                prompts,
                llm,
                Collections.emptyList(),
                Collections.emptyList(),
                List.of("kubernetes-diagnostics"),
                List.of("validation-rules"),
                validation,
                List.of("run"),
                new Agent.SchemaRef("schemas/input.schema.json"),
                new Agent.SchemaRef("schemas/output.schema.json"),
                Agent.Limits.defaultLimits()
        );

        Agent agentDefinition = new Agent("causa/v1", "Agent", metadata, spec);
        RunnableAgent runnableAgent = new RunnableAgent(agentDefinition);

        AgentRequest request = AgentRequest.builder()
                .id("run-123")
                .correlationId("corr-456")
                .agentName("diagnosis")
                .operation("run")
                .input(Map.of("alertName", "OOMKilled", "namespace", "default"))
                .build();

        AgentResult result = runnableAgent.run(request);

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo("run-123");
        assertThat(result.correlationId()).isEqualTo("corr-456");
        assertThat(result.agentName()).isEqualTo("diagnosis");
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.output()).containsEntry("alertName", "OOMKilled");
        assertThat(result.validationResult()).isNotNull();
        assertThat(result.validationResult().verdict()).isEqualTo("VERIFIED");
    }

    @Test
    void shouldRequireStatusWhenBuildingAgentResult() {
        assertThatThrownBy(() -> AgentResult.builder()
                .id("run-123")
                .agentName("diagnosis")
                .build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Execution status must be explicitly set");
    }

    @Test
    void shouldDefensivelyCopyCollectionsInContracts() {
        Map<String, Object> mutableInput = new java.util.HashMap<>();
        mutableInput.put("key", "initial");

        AgentRequest request = AgentRequest.builder()
                .id("run-defensive")
                .agentName("diagnosis")
                .input(mutableInput)
                .build();

        mutableInput.put("key", "mutated");
        assertThat(request.input().get("key")).isEqualTo("initial");
        assertThatThrownBy(() -> request.input().put("new", "val"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
