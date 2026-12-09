package com.causa.agent.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.util.Map;
import java.util.Optional;

/**
 * Deployment-side configuration for the agent runtime (see architecture section 3).
 * <p>
 * {@code agent.yaml} only holds names and references. Everything environment specific lives here:
 * which agent this container runs, the LLM endpoint, MCP server URLs and where skills are shipped.
 */
@ConfigMapping(prefix = "causa.agent")
public interface AgentRuntimeConfig {

    /** Agent this container runs ({@code AGENT_NAME}). Empty when the container is not an agent. */
    Optional<String> name();

    /** Directory holding one folder per agent, each with an {@code agent.yaml}. */
    @WithDefault("agents")
    String definitionsDir();

    Llm llm();

    Skills skills();

    /** MCP servers keyed by the name used in {@code agent.yaml} {@code mcpServers[].name}. */
    Map<String, McpServer> mcp();

    /**
     * Same settings and env var names as Causa's {@code causa.llm.*} (LLM_PROVIDER, LLM_MODEL_NAME, ...).
     * Agents have no database, so they read what the harness reads from {@code llm_configs} from env instead.
     */
    interface Llm {
        /** One of {@code anthropic}, {@code vertex-ai-anthropic}, {@code openai} (OpenAI-compatible endpoint). */
        Optional<String> provider();

        Optional<String> modelName();

        Optional<String> baseUrl();

        Optional<String> apiKey();

        @WithDefault("180")
        int timeoutSeconds();

        /** Only read when {@code provider} is {@code vertex-ai-anthropic}. */
        Vertex vertex();
    }

    /** Settings specific to Claude on Google Vertex AI. Ignored by the other providers. */
    interface Vertex {
        Optional<String> projectId();

        @WithDefault("us-east5")
        String location();

        /** Base64-encoded ADC JSON. */
        Optional<String> credentials();
    }

    interface Skills {
        /** Directory containing one folder per skill, each with a {@code SKILL.md}. */
        @WithDefault("skills")
        String directory();
    }

    interface McpServer {
        String url();

        @WithDefault("30")
        int timeoutSec();
    }
}
