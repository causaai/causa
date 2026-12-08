package com.causa.agents;

import com.causa.agents.registry.Agent;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class AgentFactory {

    public RunnableAgent create(Agent agent) {
        return new RunnableAgent(agent);
    }
}
