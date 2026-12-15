package com.causa.app.orchestrator;

import com.causa.app.agent.AgentInputException;
import com.causa.app.agent.AgentInstance;
import com.causa.app.agent.AgentOutputException;
import com.causa.app.agent.AgentRegistry;
import com.causa.app.agent.AgentResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/** Runs a worker through the existing {@link AgentRegistry}: {@code find(name).run(input)}. */
@ApplicationScoped
@DefaultBean
public class RegistryWorkerInvoker implements WorkerInvoker {

    private static final Logger LOG = Logger.getLogger(RegistryWorkerInvoker.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    AgentRegistry registry;

    /** Dev only: answer with canned output when an agent is not registered, instead of failing the step. */
    @ConfigProperty(name = "causa.orchestrator.stub-workers", defaultValue = "false")
    boolean stubWorkers;

    @Override
    public JsonNode invoke(String agentName, ObjectNode input) {
        Optional<AgentInstance> agentOpt = registry.find(agentName);
        if (agentOpt.isEmpty()) {
            if (!stubWorkers) {
                throw OrchestratorException.fatal("agent '" + agentName + "' is not registered (available: "
                        + registry.agents().keySet() + ")");
            }
            LOG.warnf("STUB_WORKER agent='%s' is not registered; returning stub output for trial", agentName);
            return stubOutput(agentName);
        }
        AgentInstance agent = agentOpt.get();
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

    private static JsonNode stubOutput(String agent) {
        return switch (agent) {
            case "diagnosis-agent" -> MAPPER.createObjectNode()
                    .set("diagnosis_json", MAPPER.createObjectNode()
                            .put("root_cause", "heap exhaustion in payment service")
                            .put("confidence", 0.95));
            case "performance-agent" -> MAPPER.createObjectNode()
                    .put("optimizations_found", true)
                    .set("performance_diagnosis_json", MAPPER.createObjectNode()
                            .put("recommendation", "raise memory limit to 2Gi"));
            case "scm-agent" -> MAPPER.createObjectNode()
                    .put("pr_url", "https://github.com/my-org/my-repo/pull/42");
            default -> throw OrchestratorException.fatal("agent '" + agent + "' is not available in the registry");
        };
    }
}
