package com.causa.agent.api;

import com.causa.agent.RunnableAgent;
import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.agent.registry.Agent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.Instant;
import java.util.Collections;

/**
 * REST endpoint for agent invocation (`POST /agent/invoke`).
 * Serves agent execution requests when running with {@code CAUSA_ROLE=agent}.
 */
@Path("/agent")
@ApplicationScoped
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AgentInvokeResource {

    @POST
    @Path("/invoke")
    public Response invoke(AgentRequest request) {
        if (request == null) {
            AgentResult errorResult = AgentResult.builder()
                    .status(AgentResult.Status.FAILED)
                    .error("Missing agent request payload")
                    .startedAt(Instant.now())
                    .finishedAt(Instant.now())
                    .build();
            return Response.status(Response.Status.BAD_REQUEST).entity(errorResult).build();
        }

        String agentName = request.agentName() != null ? request.agentName() : "diagnosis";

        // Baseline runnable agent for scaffolding invocation
        Agent.Metadata metadata = new Agent.Metadata(agentName, "Causa Scaffolding Agent");
        Agent.Spec spec = new Agent.Spec(
                new Agent.Prompts("prompts/system.md", "prompts/task.md"),
                new Agent.LlmConfig("platform-default", 0.1, 4096),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                new Agent.ValidationConfig(true, true, "WEIGHTED_AVERAGE"),
                Collections.singletonList(request.operation()),
                new Agent.SchemaRef("schemas/input.schema.json"),
                new Agent.SchemaRef("schemas/output.schema.json"),
                Agent.Limits.defaultLimits()
        );

        Agent agentDefinition = new Agent("causa/v1", "Agent", metadata, spec);
        RunnableAgent runner = new RunnableAgent(agentDefinition);

        AgentResult result = runner.run(request);
        return Response.ok(result).build();
    }
}
