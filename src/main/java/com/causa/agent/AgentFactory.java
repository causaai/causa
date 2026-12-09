package com.causa.agent;

import com.causa.agent.llm.ChatModelFactory;
import com.causa.agent.mcp.McpToolProviderFactory;
import com.causa.agent.registry.Agent;
import com.causa.agent.skills.SkillsToolProviderFactory;
import dev.langchain4j.agentic.AgenticServices;
import dev.langchain4j.agentic.UntypedAgent;
import dev.langchain4j.agentic.agent.UntypedAgentBuilder;
import dev.langchain4j.service.tool.ToolProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Maps an {@link Agent} definition (agent.yaml) onto the {@code langchain4j-agentic} builder.
 * <p>
 * One generic {@link UntypedAgent} serves every agent, so there is no per-agent Java. This is the only class,
 * together with the factories it calls, that touches agentic types (architecture section 9).
 */
@ApplicationScoped
public class AgentFactory {

    /** Key under which the agent's final answer is stored in the agentic scope. */
    public static final String OUTPUT_KEY = "result";

    /** Key of the rendered task text passed to the agent. */
    public static final String TASK_KEY = "task";

    private final ChatModelFactory chatModelFactory;
    private final McpToolProviderFactory mcpToolProviderFactory;
    private final SkillsToolProviderFactory skillsToolProviderFactory;

    @Inject
    public AgentFactory(ChatModelFactory chatModelFactory,
                        McpToolProviderFactory mcpToolProviderFactory,
                        SkillsToolProviderFactory skillsToolProviderFactory) {
        this.chatModelFactory = Objects.requireNonNull(chatModelFactory, "chatModelFactory");
        this.mcpToolProviderFactory = Objects.requireNonNull(mcpToolProviderFactory, "mcpToolProviderFactory");
        this.skillsToolProviderFactory = Objects.requireNonNull(skillsToolProviderFactory, "skillsToolProviderFactory");
    }

    /**
     * @param definition parsed agent.yaml
     * @param agentDir   folder holding agent.yaml, used to resolve {@code prompts.*} files
     * @return a ready agent. Invoke it with a map holding the rendered task under {@link #TASK_KEY}
     */
    public UntypedAgent create(Agent definition, Path agentDir) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(agentDir, "agentDir");
        Agent.Spec spec = definition.spec();
        if (!spec.hasLlm()) {
            throw new IllegalArgumentException("Agent '" + definition.name() + "' has no llm block");
        }

        UntypedAgentBuilder builder = AgenticServices.agentBuilder()
                .name(definition.name())
                .description(definition.description())
                .outputKey(OUTPUT_KEY)
                .returnType(String.class)
                .chatModel(chatModelFactory.create(spec.llm()))
                .maxSequentialToolsInvocations(spec.limits().maxToolCalls());

        if (spec.prompts() != null && spec.prompts().system() != null) {
            builder.systemMessage(readPrompt(agentDir, spec.prompts().system()));
        }
        // The task prompt is rendered by AgentRuntime from the request input, then passed in as one variable.
        builder.userMessage("{{" + TASK_KEY + "}}")
                .inputKey(String.class, TASK_KEY);

        List<ToolProvider> providers = new ArrayList<>();
        mcpToolProviderFactory.create(spec.mcpServers()).ifPresent(providers::add);
        skillsToolProviderFactory.create(spec.skills()).ifPresent(providers::add);
        if (!providers.isEmpty()) {
            builder.toolProviders(providers);
        }

        return builder.build();
    }

    /** @return the task prompt text, or null if the agent has none */
    public String taskTemplate(Agent definition, Path agentDir) {
        Agent.Prompts prompts = definition.spec().prompts();
        return prompts != null && prompts.task() != null ? readPrompt(agentDir, prompts.task()) : null;
    }

    private static String readPrompt(Path agentDir, String relativePath) {
        Path base = agentDir.toAbsolutePath().normalize();
        Path file = base.resolve(relativePath).normalize();
        if (!file.startsWith(base)) {
            throw new IllegalArgumentException("Prompt path escapes the agent folder: " + relativePath);
        }
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read prompt file " + relativePath, e);
        }
    }
}
