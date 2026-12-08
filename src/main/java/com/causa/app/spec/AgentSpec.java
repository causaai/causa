package com.causa.app.spec;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

/** Typed model of agent.yaml. Unknown keys are ignored so richer specs still load. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentSpec(
        String apiVersion,
        String id,
        String version,
        String description,
        Llm llm,
        Map<String, String> prompts,
        List<String> skills,
        Mcp mcp,
        Limits limits,
        SchemaRef input,
        SchemaRef output,
        Validation validation) {

    /**
     * Output validation by declarative rulesets. {@code rulesets} maps a label to a file (all are applied);
     * an empty map disables validation. evidence_source, require_citations and claims_from are accepted but not enforced.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Validation(
            Map<String, String> rulesets,
            String aggregation,
            Thresholds thresholds,
            Map<String, String> gate) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Thresholds(Double supported, Double partial) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Llm(
            String provider,
            String model,
            Double temperature,
            @JsonProperty("max_tool_iterations") Integer maxToolIterations) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Mcp(
            List<String> servers,
            @JsonProperty("allow_tools") List<String> allowTools,
            @JsonProperty("deny_tools") List<String> denyTools) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Limits(
            String timeout,
            @JsonProperty("max_tokens") Integer maxTokens,
            @JsonProperty("max_tool_calls") Integer maxToolCalls,
            @JsonProperty("max_result_bytes") Integer maxResultBytes) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SchemaRef(String schema) {}
}
