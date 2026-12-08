package com.causa.agent.api;

import com.causa.agent.AgentFactory;
import com.causa.agent.RunnableAgent;
import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.agent.common.constants.AgentConstants;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.Instant;
import java.util.Objects;

/**
 * REST endpoint for agent invocation (`POST /agent/invoke`).
 * Serves agent execution requests when running with {@code CAUSA_ROLE=agent}.
 */
@Path("/agent")
@ApplicationScoped
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AgentInvokeResource {

    private final AgentFactory agentFactory;

    @Inject
    public AgentInvokeResource(AgentFactory agentFactory) {
        this.agentFactory = Objects.requireNonNull(agentFactory, AgentConstants.ERR_AGENT_FACTORY_NULL);
    }

    @POST
    @Path("/invoke")
    public Response invoke(AgentRequest request) {
        if (request == null) {
            AgentResult errorResult = AgentResult.builder()
                    .status(AgentResult.Status.FAILED)
                    .error(AgentConstants.ERR_AGENT_REQUEST_PAYLOAD_MISSING)
                    .startedAt(Instant.now())
                    .finishedAt(Instant.now())
                    .build();
            return Response.status(Response.Status.BAD_REQUEST).entity(errorResult).build();
        }

        RunnableAgent runner = agentFactory.createOrDefault(request.agentName());
        AgentResult result = runner.run(request);
        return Response.ok(result).build();
    }
}
