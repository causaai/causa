package com.causa.agents.registry;

import java.util.List;
import java.util.Set;

/**
 * Immutable data record representing an agent's definition parsed from {@code agent.yaml}.
 *
 * <p>Contains metadata, execution limits, LLM configurations, tool permissions,
 * and references to prompts and skills for a specific agent.
 *
 * @param apiVersion schema version (e.g., "causa/v1")
 * @param kind       resource kind (e.g., "Agent")
 * @param metadata   identifying metadata (name, description)
 * @param spec       full agent specification
 */
public record Agent(
    String apiVersion,
    String kind,
    Metadata metadata,
    Spec spec
) {
    /**
     * Agent metadata attributes.
     *
     * @param name        unique name identifier of the agent
     * @param description human-readable summary of the agent's purpose
     */
    public record Metadata(
        String name,
        String description
    ) {}

    /**
     * Specification details for an agent.
     *
     * @param prompts    file references for system and task prompts
     * @param llm        LLM settings (temperature, maxTokens, model ref)
     * @param workflows  names of pre-LLM workflow steps to execute
     * @param mcpServers list of MCP servers and tool permissions
     * @param skills     skill names assigned to this agent
     * @param rules      ruleset names for rule-based validation
     * @param validation configuration for self-validation
     * @param operations supported operations (e.g., "propose", "open-pr")
     * @param input      input JSON schema reference
     * @param output     output JSON schema reference
     * @param limits     execution constraints (timeout, tool call caps)
     */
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

    /**
     * Paths to prompt markdown files.
     *
     * @param system path to the system prompt template
     * @param task   path to the task prompt template
     */
    public record Prompts(
        String system,
        String task
    ) {}

    /**
     * LLM model configuration parameters.
     *
     * @param ref         reference key to platform LLM configuration
     * @param temperature sampling temperature for model generation
     * @param maxTokens   maximum tokens to generate in response
     */
    public record LlmConfig(
        String ref,
        Double temperature,
        Integer maxTokens
    ) {}

    /**
     * MCP server connection configuration and permission grants.
     *
     * @param name          unique name of the MCP server
     * @param credentialRef name of the environment variable or mounted secret holding credentials
     * @param permissions   tool execution grants categorized by verb
     */
    public record McpServerConfig(
        String name,
        String credentialRef,
        Permissions permissions
    ) {}

    /**
     * Granular permissions mapping action verbs to allowed MCP tool names.
     *
     * @param get    read-only tool names
     * @param create resource creation tool names
     * @param update resource modification tool names
     * @param delete resource deletion tool names
     */
    public record Permissions(
        Set<String> get,
        Set<String> create,
        Set<String> update,
        Set<String> delete
    ) {
        /**
         * Checks whether the specified tool name is allowed under any granted verb.
         *
         * @param toolName the tool name to check
         * @return {@code true} if allowed, {@code false} otherwise
         */
        public boolean isToolAllowed(String toolName) {
            return (get != null && get.contains(toolName)) ||
                   (create != null && create.contains(toolName)) ||
                   (update != null && update.contains(toolName)) ||
                   (delete != null && delete.contains(toolName));
        }
    }

    /**
     * Validation settings for agent self-checking.
     *
     * @param llm       whether LLM-based assertion checking is enabled
     * @param rules     whether deterministic rule-based checking is enabled
     * @param aggregate strategy for combining verdicts (e.g., "WEIGHTED_AVERAGE")
     */
    public record ValidationConfig(
        boolean llm,
        boolean rules,
        String aggregate
    ) {}

    /**
     * Reference to a JSON schema file.
     *
     * @param schema relative path to the schema definition
     */
    public record SchemaRef(
        String schema
    ) {}

    /**
     * Runtime execution caps and limits.
     *
     * @param timeoutSec    maximum execution time before timing out
     * @param maxToolCalls  maximum cumulative tool calls allowed per run
     * @param maxIterations maximum reasoning loop iterations allowed
     */
    public record Limits(
        Integer timeoutSec,
        Integer maxToolCalls,
        Integer maxIterations
    ) {}
}
