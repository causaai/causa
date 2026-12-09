package com.causa.orchestrator;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestratorTest {

    private final List<String> agentsCalled = new ArrayList<>();
    private final List<AgentRequest> requests = new ArrayList<>();

    private Orchestrator orchestrator() {
        return new Orchestrator((name, request) -> {
            agentsCalled.add(name);
            requests.add(request);
            return AgentResult.builder().id(request.id()).correlationId(request.correlationId()).agentName(name)
                    .operation(request.operation()).status(AgentResult.Status.SUCCEEDED)
                    .output(Map.of("result", "{\"rootCause\":\"oom\"}")).startedAt(Instant.now()).build();
        });
    }

    @Test
    void returnsTheAgentsResultAsTheReport() {
        AgentResult result = orchestrator().run("diagnosis", Map.of("namespace", "shop"), "corr-1");

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.agentName()).isEqualTo("diagnosis");
        assertThat(result.output()).containsEntry("result", "{\"rootCause\":\"oom\"}");
    }

    @Test
    void callsTheNamedAgentWithTheInputAndRunOperation() {
        orchestrator().run("perf", Map.of("namespace", "shop", "workload", "cart"), "corr-1");

        assertThat(agentsCalled).containsExactly("perf");
        AgentRequest request = requests.get(0);
        assertThat(request.agentName()).isEqualTo("perf");
        assertThat(request.operation()).isEqualTo("run");
        assertThat(request.input()).containsOnly(Map.entry("namespace", "shop"), Map.entry("workload", "cart"));
    }

    @Test
    void theCorrelationIdIsPassedThroughAndNotLeakedIntoTheInput() {
        orchestrator().run("diagnosis", Map.of("namespace", "shop"), "corr-1");

        assertThat(requests.get(0).correlationId()).isEqualTo("corr-1");
        assertThat(requests.get(0).input()).doesNotContainKey(Orchestrator.CORRELATION_KEY);
    }

    @Test
    void aCorrelationIdIsGeneratedWhenNoneIsGiven() {
        Orchestrator orchestrator = orchestrator();

        orchestrator.run("diagnosis", Map.of(), null);
        orchestrator.run("diagnosis", Map.of(), null);

        assertThat(requests.get(0).correlationId()).isNotBlank();
        assertThat(requests.get(1).correlationId()).isNotBlank().isNotEqualTo(requests.get(0).correlationId());
    }

    @Test
    void everyRunGetsItsOwnRequestId() {
        Orchestrator orchestrator = orchestrator();

        orchestrator.run("diagnosis", Map.of(), "c");
        orchestrator.run("diagnosis", Map.of(), "c");

        assertThat(requests.get(0).id()).isNotBlank().isNotEqualTo(requests.get(1).id());
    }

    @Test
    void nullInputIsTreatedAsEmpty() {
        AgentResult result = orchestrator().run("diagnosis", null, "c");

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(requests.get(0).input()).isEmpty();
    }

    @Test
    void theCallersInputMapIsNotModified() {
        Map<String, Object> input = new HashMap<>(Map.of("namespace", "shop"));

        orchestrator().run("diagnosis", input, "corr-1");

        assertThat(input).containsOnlyKeys("namespace");
    }

    @Test
    void sameOrchestratorServesDifferentAgentsAndKeepsTheirInputsApart() {
        Orchestrator orchestrator = orchestrator();

        orchestrator.run("diagnosis", Map.of("a", 1), "c1");
        orchestrator.run("perf", Map.of("b", 2), "c2");
        orchestrator.run("diagnosis", Map.of("c", 3), "c3");

        assertThat(agentsCalled).containsExactly("diagnosis", "perf", "diagnosis");
        assertThat(requests.get(0).input()).containsOnlyKeys("a");
        assertThat(requests.get(1).input()).containsOnlyKeys("b");
        assertThat(requests.get(2).input()).containsOnlyKeys("c");
        assertThat(requests.get(2).correlationId()).isEqualTo("c3");
    }

    @Test
    void aFailedAgentResultIsReturnedUnchanged() {
        Orchestrator orchestrator = new Orchestrator((name, request) -> AgentResult.builder()
                .status(AgentResult.Status.TIMED_OUT).error("Agent exceeded timeout").agentName(name).build());

        AgentResult result = orchestrator.run("diagnosis", Map.of(), "c");

        assertThat(result.status()).isEqualTo(AgentResult.Status.TIMED_OUT);
        assertThat(result.error()).isEqualTo("Agent exceeded timeout");
    }
}
