package com.causa.agent.contract;

import com.causa.agent.validation.ValidationResult;
import com.causa.agent.validation.Verdict;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContractTest {

    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void requestDefaultsOperationToRunAndCollectionsToEmpty() {
        AgentRequest request = new AgentRequest("1", null, "diag", " ", null, null);

        assertThat(request.operation()).isEqualTo("run");
        assertThat(request.input()).isEmpty();
        assertThat(request.parameters()).isEmpty();
    }

    @Test
    void requestCollectionsAreCopiedAndImmutable() {
        Map<String, Object> input = new java.util.HashMap<>(Map.of("a", 1));
        AgentRequest request = new AgentRequest("1", null, "diag", "run", input, null);
        input.put("b", 2);

        assertThat(request.input()).containsOnlyKeys("a");
        assertThatThrownBy(() -> request.input().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void requestReadsFromJsonWithMissingFields() throws Exception {
        AgentRequest request = JSON.readValue("{\"input\":{\"workload\":\"cart\"}}", AgentRequest.class);

        assertThat(request.operation()).isEqualTo("run");
        assertThat(request.input()).containsEntry("workload", "cart");
        assertThat(request.agentName()).isNull();
    }

    @Test
    void resultBuilderRequiresAStatus() {
        assertThatThrownBy(() -> AgentResult.builder().build()).isInstanceOf(NullPointerException.class);
    }

    @Test
    void resultOutputIsCopiedAndNullBecomesEmpty() {
        Map<String, Object> output = new java.util.HashMap<>(Map.of("result", "x"));
        AgentResult result = AgentResult.builder().status(AgentResult.Status.SUCCEEDED).output(output).build();
        output.put("later", "y");

        assertThat(result.output()).containsOnlyKeys("result");
        assertThat(AgentResult.builder().status(AgentResult.Status.FAILED).output(null).build().output()).isEmpty();
        assertThatThrownBy(() -> result.output().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void resultOmitsNullFieldsInJson() throws Exception {
        JsonNode json = JSON.readTree(JSON.writeValueAsString(
                AgentResult.builder().status(AgentResult.Status.FAILED).error("boom").build()));

        assertThat(json.has("validationResult")).isFalse();
        assertThat(json.has("externalRef")).isFalse();
        assertThat(json.get("error").asText()).isEqualTo("boom");
        assertThat(json.get("status").asText()).isEqualTo("FAILED");
    }

    @Test
    void resultSurvivesAJsonRoundTripIncludingValidation() throws Exception {
        Instant now = Instant.parse("2026-01-02T03:04:05Z");
        AgentResult original = AgentResult.builder()
                .id("r").correlationId("c").agentName("diag").operation("run")
                .status(AgentResult.Status.SUCCEEDED)
                .output(Map.of("result", "{\"a\":1}"))
                .validationResult(new ValidationResult(Verdict.VERIFIED, 1.0, Verdict.VERIFIED, Verdict.SKIPPED, Map.of("rules", "ok")))
                .externalRef("https://example.invalid/issues/1")
                .startedAt(now).finishedAt(now)
                .build();

        AgentResult copy = JSON.readValue(JSON.writeValueAsString(original), AgentResult.class);

        assertThat(copy).isEqualTo(original);
    }
}
