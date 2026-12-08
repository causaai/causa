package com.causa.agent;

import com.causa.agent.registry.Agent;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Factory service for creating {@link RunnableAgent} instances from {@link Agent} definitions.
 */
@ApplicationScoped
public class AgentFactory {

    /**
     * Instantiates a ready-to-run {@link RunnableAgent}.
     *
     * @param agent parsed agent definition
     * @return executable {@link RunnableAgent}
     */
    public RunnableAgent create(Agent agent) {
        return new RunnableAgent(agent);
    }
}
