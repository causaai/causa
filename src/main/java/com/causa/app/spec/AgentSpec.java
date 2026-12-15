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
            @JsonProperty("rulesets") Map<String, String> rulesets,
            @JsonProperty("select") Select select,
            @JsonProperty("aggregation") String aggregation,
            @JsonProperty("thresholds") Thresholds thresholds,
            @JsonProperty("gate") Map<String, String> gate) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Select(
            String by,
            Map<String, List<String>> mappings) {

        @com.fasterxml.jackson.annotation.JsonCreator
        public static Select fromJson(
                @JsonProperty("by") String by,
                @JsonProperty("mappings") Map<String, List<String>> mappings,
                @com.fasterxml.jackson.annotation.JsonAnySetter Map<String, Object> additional) {
            Map<String, List<String>> map = new java.util.LinkedHashMap<>();
            if (mappings != null) {
                map.putAll(mappings);
            }
            if (additional != null) {
                for (Map.Entry<String, Object> entry : additional.entrySet()) {
                    if ("by".equalsIgnoreCase(entry.getKey()) || "mappings".equalsIgnoreCase(entry.getKey())) {
                        continue;
                    }
                    Object val = entry.getValue();
                    if (val instanceof List<?> list) {
                        if (!list.stream().allMatch(String.class::isInstance)) {
                            throw new SpecException("validation.select mapping '" + entry.getKey()
                                    + "' must be a string or a list of strings");
                        }
                        map.put(entry.getKey(), list.stream().map(String.class::cast).toList());
                    } else if (val instanceof String s) {
                        map.put(entry.getKey(), List.of(s));
                    } else {
                        throw new SpecException("validation.select mapping '" + entry.getKey()
                                + "' must be a string or a list of strings");
                    }
                }
            }
            return new Select(by, Map.copyOf(map));
        }

        public List<String> resolveRulesets(String key) {
            if (key == null || mappings == null) {
                return List.of();
            }
            for (Map.Entry<String, List<String>> entry : mappings.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(key.trim())) {
                    return entry.getValue();
                }
            }
            return List.of();
        }
    }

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
