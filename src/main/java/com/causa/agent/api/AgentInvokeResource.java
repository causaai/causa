package com.causa.agent.api;

import com.causa.agent.AgentRuntime;
import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.Instant;
import java.util.Optional;

/**
 * {@code POST /agent/invoke}. Runs the agent this container was started for.
 */
@Path("/agent")
@ApplicationScoped
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AgentInvokeResource {

    private final AgentRuntime runtime;

    @Inject
    public AgentInvokeResource(AgentRuntime runtime) {
        this.runtime = runtime;
    }

    @POST
    @Path("/invoke")
    public Response invoke(AgentRequest request) {
        if (request == null) {
            return error(Response.Status.BAD_REQUEST, "Request body is required");
        }
        Optional<String> name = runtime.agentName();
        if (name.isEmpty()) {
            return error(Response.Status.SERVICE_UNAVAILABLE, "No agent is running in this container");
        }
        if (request.agentName() != null && !request.agentName().equals(name.get())) {
            return error(Response.Status.BAD_REQUEST, "Request is for a different agent");
        }
        return Response.ok(runtime.run(request)).build();
    }

    private static Response error(Response.Status status, String message) {
        AgentResult body = AgentResult.builder()
                .status(AgentResult.Status.FAILED)
                .error(message)
                .startedAt(Instant.now())
                .finishedAt(Instant.now())
                .build();
        return Response.status(status).entity(body).build();
    }
}
