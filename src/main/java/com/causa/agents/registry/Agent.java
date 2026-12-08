package com.causa.agents.registry;

import java.util.List;
import java.util.Set;

public record Agent(
    String apiVersion,
    String kind,
    Metadata metadata,
    Spec spec
) {
    public record Metadata(
        String name,
        String description
    ) {}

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
    ) {}

    public record Prompts(
        String system,
        String task
    ) {}

    public record LlmConfig(
        String ref,
        Double temperature,
        Integer maxTokens
    ) {}

    public record McpServerConfig(
        String name,
        String credentialRef,
        Permissions permissions
    ) {}

    public record Permissions(
        Set<String> get,
        Set<String> create,
        Set<String> update,
        Set<String> delete
    ) {
        public boolean isToolAllowed(String toolName) {
            return (get != null && get.contains(toolName)) ||
                   (create != null && create.contains(toolName)) ||
                   (update != null && update.contains(toolName)) ||
                   (delete != null && delete.contains(toolName));
        }
    }

    public record ValidationConfig(
        boolean llm,
        boolean rules,
        String aggregate
    ) {}

    public record SchemaRef(
        String schema
    ) {}

    public record Limits(
        Integer timeoutSec,
        Integer maxToolCalls,
        Integer maxIterations
    ) {}
}
