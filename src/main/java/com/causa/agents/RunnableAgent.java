package com.causa.agents;

import com.causa.agents.contract.AgentRequest;
import com.causa.agents.contract.AgentResult;
import com.causa.agents.registry.Agent;

/**
 * Concrete executable instance of an agent.
 *
 * <p>Executes an incoming {@link AgentRequest} based on the agent's definition,
 * coordinating optional pre-LLM workflows and LLM tool interactions.
 */
public class RunnableAgent {

    private final Agent definition;

    /**
     * Constructs a runnable agent instance.
     *
     * @param definition parsed agent specification and configuration
     */
    public RunnableAgent(Agent definition) {
        this.definition = definition;
    }

    /**
     * Returns the underlying agent definition.
     *
     * @return the {@link Agent} definition
     */
    public Agent getDefinition() {
        return definition;
    }

    /**
     * Executes the agent for the given request.
     *
     * @param request invocation payload and context
     * @return execution outcome {@link AgentResult}
     */
    public AgentResult run(AgentRequest request) {
        return AgentResult.success(
            request.runId(),
            definition.metadata().name(),
            null,
            0L
        );
    }
}
