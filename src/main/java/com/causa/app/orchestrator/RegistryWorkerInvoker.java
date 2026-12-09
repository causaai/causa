package com.causa.app.orchestrator;

import com.causa.app.agent.AgentInputException;
import com.causa.app.agent.AgentInstance;
import com.causa.app.agent.AgentOutputException;
import com.causa.app.agent.AgentRegistry;
import com.causa.app.agent.AgentResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/** Runs a worker through the existing {@link AgentRegistry}: {@code find(name).run(input)}. */
@ApplicationScoped
@DefaultBean
public class RegistryWorkerInvoker implements WorkerInvoker {

    @Inject
    AgentRegistry registry;

    @Override
    public JsonNode invoke(String agentName, ObjectNode input) {
        AgentInstance agent = registry.find(agentName).orElseThrow(() ->
                OrchestratorException.fatal("agent '" + agentName + "' is not available in the registry"));
        try {
            AgentResult result = agent.run(input);
            return result.output();
        } catch (AgentInputException e) {
            // the same input would be rejected again
            throw OrchestratorException.fatal("agent '" + agentName + "' rejected its input: " + e.getMessage());
        } catch (AgentOutputException e) {
            throw new OrchestratorException("agent '" + agentName + "' returned invalid output: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new OrchestratorException("agent '" + agentName + "' failed: " + e.getMessage(), e);
        }
    }
}
