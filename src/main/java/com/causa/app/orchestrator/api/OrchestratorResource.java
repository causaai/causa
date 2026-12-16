package com.causa.app.orchestrator.api;

import com.causa.app.orchestrator.HandoffBag;
import com.causa.app.orchestrator.OrchestratorException;
import com.causa.app.orchestrator.RunStatus;
import com.causa.app.orchestrator.WorkflowOrchestrator;
import com.causa.app.orchestrator.WorkflowRunResult;
import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Manual trigger for the demo workflows. The body is the initial handoff, for example
 * {@code {"target_workload":"payments","alert_fingerprint":"abc"}}.
 * 200 the run finished (SUCCEEDED, NO_ACTION or SKIPPED_DUPLICATE), 502 a step failed, 404 no such demo.
 */
@Path("/api/orchestrator/demo")
@Produces(MediaType.APPLICATION_JSON)
public class OrchestratorResource {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    WorkflowOrchestrator orchestrator;

    @ConfigProperty(name = "causa.orchestrator.performance-agent.repository-url")
    String demo2RepositoryUrl;

    @POST
    @Path("/{n}")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response run(@PathParam("n") String n, JsonNode input) {
        if (!n.equals("1") && !n.equals("2")) {
            return error(404, "No such demo '" + n + "' (expected 1 or 2)");
        }
        try {
            JsonNode seeded = "2".equals(n) ? seedDemo2RepositoryUrl(input) : input;
            WorkflowRunResult result = orchestrator.run("DEMO_" + n, seeded);
            return Response.status(result.status() == RunStatus.FAILED ? 502 : 200).entity(result).build();
        } catch (OrchestratorException e) {
            return error(400, e.getMessage());
        } catch (SpecException e) {
            return error(500, e.getMessage());
        }
    }

    /**
     * DEMO_2 always uses the server-configured repository URL for issue/PR writes.
     * Caller-supplied {@code repository_url} is ignored so an unauthenticated POST cannot
     * redirect the configured GitHub token at an arbitrary repo.
     */
    private JsonNode seedDemo2RepositoryUrl(JsonNode input) {
        ObjectNode bag = input != null && input.isObject()
                ? ((ObjectNode) input).deepCopy()
                : JSON.createObjectNode();
        if (demo2RepositoryUrl == null || demo2RepositoryUrl.isBlank()) {
            bag.remove(HandoffBag.REPOSITORY_URL);
            return bag;
        }
        bag.put(HandoffBag.REPOSITORY_URL, demo2RepositoryUrl.strip());
        return bag;
    }

    private static Response error(int status, String message) {
        return Response.status(status).entity(Map.of("error", message, "details", List.of())).build();
    }
}
