package com.causa.agent.registry;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable data object representing a parsed agent definition (agent.yaml).
 * Contains names, schemas, and references only; carries no runnable state or LangChain4j types.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Agent(
        String apiVersion,
        String kind,
        Metadata metadata,
        Spec spec
) {
    public Agent {
        if (metadata == null) {
            metadata = new Metadata("", "");
        }
        if (spec == null) {
            spec = Spec.empty();
        }
    }

    public String name() {
        return metadata.name();
    }

    public String description() {
        return metadata.description();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Metadata(
            String name,
            String description
    ) {
        public Metadata {
            if (name == null) name = "";
            if (description == null) description = "";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Spec(
            Prompts prompts,
            LlmConfig llm,
            List<String> workflows,
            List<McpServerConfig> mcpServers,
            List<String> skills,
            List<String> rules,
            ValidationConfig validation,
            List<String> operations,
            SchemaRef input,
            SchemaRef output,
            Limits limits
    ) {
        public Spec {
            workflows = workflows != null ? List.copyOf(workflows) : Collections.emptyList();
            mcpServers = mcpServers != null ? List.copyOf(mcpServers) : Collections.emptyList();
            skills = skills != null ? List.copyOf(skills) : Collections.emptyList();
            rules = rules != null ? List.copyOf(rules) : Collections.emptyList();
            operations = operations != null ? List.copyOf(operations) : List.of("run");
            if (limits == null) limits = Limits.defaultLimits();
        }

        public static Spec empty() {
            return new Spec(null, null, Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyList(), Collections.emptyList(), null, List.of("run"), null, null, Limits.defaultLimits());
        }

        public boolean hasLlm() {
            return llm != null;
        }

        public boolean hasValidation() {
            return validation != null;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Prompts(
            String system,
            String task
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LlmConfig(
            String ref,
            Double temperature,
            Integer maxTokens
    ) {
        public LlmConfig {
            if (ref == null || ref.isBlank()) ref = "platform-default";
            if (temperature == null) temperature = 0.1;
            if (maxTokens == null) maxTokens = 4096;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record McpServerConfig(
            String name,
            String credentialRef,
            Map<String, List<String>> permissions
    ) {
        public McpServerConfig {
            permissions = permissions != null
                    ? Collections.unmodifiableMap(permissions.entrySet().stream()
                            .collect(java.util.stream.Collectors.toMap(
                                    Map.Entry::getKey,
                                    e -> e.getValue() != null ? List.copyOf(e.getValue()) : Collections.emptyList(),
                                    (a, b) -> b,
                                    java.util.LinkedHashMap::new)))
                    : Collections.emptyMap();
        }

        public List<String> getAllowedTools() {
            return permissions.values().stream()
                    .flatMap(List::stream)
                    .distinct()
                    .toList();
        }

        public boolean isToolAllowed(String toolName) {
            return permissions.values().stream()
                    .anyMatch(tools -> tools != null && tools.contains(toolName));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ValidationConfig(
            Boolean llm,
            Boolean rules,
            String aggregate
    ) {
        public ValidationConfig {
            if (llm == null) llm = false;
            if (rules == null) rules = false;
            if (aggregate == null || aggregate.isBlank()) aggregate = "WEIGHTED_AVERAGE";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SchemaRef(
            String schema
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Limits(
            Integer timeoutSec,
            Integer maxToolCalls
    ) {
        public Limits {
            if (timeoutSec == null || timeoutSec <= 0) timeoutSec = 300;
            if (maxToolCalls == null || maxToolCalls <= 0) maxToolCalls = 25;
        }

        public static Limits defaultLimits() {
            return new Limits(300, 25);
        }
    }
}
