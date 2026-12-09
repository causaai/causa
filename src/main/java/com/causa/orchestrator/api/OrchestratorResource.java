package com.causa.orchestrator.api;

import com.causa.agent.contract.AgentResult;
import com.causa.orchestrator.Orchestrator;
import com.causa.orchestrator.config.OrchestratorConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Map;

/**
 * Trigger endpoint: {@code POST /orchestrator/agents/{name}/run}. The body is the input for the agent. The
 * response is the agent's {@link AgentResult}.
 * <p>
 * Triggers (Alertmanager webhook, schedule) are added in front of this later. They map their payload to the
 * agent input and call {@link Orchestrator#run}.
 */
@Path("/orchestrator")
@ApplicationScoped
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class OrchestratorResource {

    private final OrchestratorConfig config;
    private final Orchestrator orchestrator;

    @Inject
    public OrchestratorResource(OrchestratorConfig config, Orchestrator orchestrator) {
        this.config = config;
        this.orchestrator = orchestrator;
    }

    @POST
    @Path("/agents/{name}/run")
    public Response run(@PathParam("name") String name, Map<String, Object> input) {
        if (!config.enabled()) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                    .entity(Map.of("error", "Orchestrator is not enabled")).build();
        }
        if (!config.agents().containsKey(name)) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "Unknown agent")).build();
        }
        AgentResult result = orchestrator.run(name, input, null);
        return Response.ok(result).build();
    }
}
