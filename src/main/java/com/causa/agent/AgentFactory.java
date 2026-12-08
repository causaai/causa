package com.causa.agent;

import com.causa.agent.registry.Agent;
import com.causa.agent.registry.AgentRegistry;
import com.causa.agent.common.constants.AgentConstants;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Collections;
import java.util.Objects;
import java.util.Optional;

/**
 * Factory service that assembles {@link RunnableAgent} instances from declarative {@link Agent} definitions.
 */
@ApplicationScoped
public class AgentFactory {

    private final AgentRegistry registry;

    @Inject
    public AgentFactory(AgentRegistry registry) {
        this.registry = Objects.requireNonNull(registry, AgentConstants.ERR_AGENT_REGISTRY_NULL);
    }

    /**
     * Assembles a {@link RunnableAgent} from an explicit {@link Agent} definition.
     *
     * @param definition Agent definition
     * @return RunnableAgent instance ready for execution
     */
    public RunnableAgent create(Agent definition) {
        Objects.requireNonNull(definition, AgentConstants.ERR_AGENT_DEFINITION_NULL);
        return new RunnableAgent(definition);
    }

    /**
     * Assembles a {@link RunnableAgent} for the registered agent name.
     *
     * @param agentName Name of the registered agent
     * @return RunnableAgent instance
     * @throws IllegalArgumentException If no agent with the given name is registered
     */
    public RunnableAgent create(String agentName) {
        if (agentName == null || agentName.isBlank()) {
            throw new IllegalArgumentException(AgentConstants.ERR_AGENT_NAME_BLANK);
        }
        return registry.get(agentName)
                .map(this::create)
                .orElseThrow(() -> new IllegalArgumentException("No agent registered with name: '" + agentName + "'"));
    }

    /**
     * Retrieves the registered agent or falls back to creating a baseline scaffolding agent.
     *
     * @param agentName Name of the target agent (defaults to "diagnosis" if blank/null)
     * @return RunnableAgent instance
     */
    public RunnableAgent createOrDefault(String agentName) {
        String effectiveName = (agentName != null && !agentName.isBlank()) ? agentName : AgentConstants.DEFAULT_AGENT_NAME;
        Optional<Agent> registered = registry.get(effectiveName);
        if (registered.isPresent()) {
            return create(registered.get());
        }

        // Baseline fallback agent for scaffolding execution
        Agent.Metadata metadata = new Agent.Metadata(effectiveName, "Causa Scaffolding Agent (" + effectiveName + ")");
        Agent.Spec spec = new Agent.Spec(
                new Agent.Prompts("prompts/system.md", "prompts/task.md"),
                new Agent.LlmConfig(AgentConstants.DEFAULT_LLM_REF, 0.1, 4096),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                new Agent.ValidationConfig(true, true, AgentConstants.DEFAULT_VALIDATION_AGGREGATE),
                Collections.singletonList(AgentConstants.DEFAULT_OPERATION),
                new Agent.SchemaRef("schemas/input.schema.json"),
                new Agent.SchemaRef("schemas/output.schema.json"),
                Agent.Limits.defaultLimits()
        );

        Agent fallbackDefinition = new Agent(AgentConstants.DEFAULT_API_VERSION, AgentConstants.DEFAULT_KIND, metadata, spec);
        return create(fallbackDefinition);
    }
}
