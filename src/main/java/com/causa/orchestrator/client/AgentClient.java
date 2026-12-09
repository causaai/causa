package com.causa.orchestrator.client;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;

/**
 * How the orchestrator talks to an agent. The orchestrator uses this interface only, never {@code AgentFactory}.
 * {@link HttpAgentClient} today, an A2A adapter later.
 */
public interface AgentClient {

    /**
     * Runs one request on the named agent. Never throws: connection problems and bad replies come back as a
     * FAILED {@link AgentResult}.
     */
    AgentResult invoke(String agentName, AgentRequest request);
}
