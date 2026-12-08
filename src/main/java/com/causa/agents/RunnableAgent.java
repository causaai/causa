package com.causa.agents;

import com.causa.agents.contract.AgentRequest;
import com.causa.agents.contract.AgentResult;
import com.causa.agents.registry.Agent;

public class RunnableAgent {
    private final Agent definition;

    public RunnableAgent(Agent definition) {
        this.definition = definition;
    }

    public Agent getDefinition() {
        return definition;
    }

    public AgentResult run(AgentRequest request) {
        return AgentResult.success(
            request.runId(),
            definition.metadata().name(),
            null,
            null,
            0L
        );
    }
}
