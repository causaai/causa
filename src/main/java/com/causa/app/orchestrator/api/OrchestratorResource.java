package com.causa.app.orchestrator.api;

import com.causa.app.orchestrator.OrchestratorException;
import com.causa.app.orchestrator.RunStatus;
import com.causa.app.orchestrator.WorkflowOrchestrator;
import com.causa.app.orchestrator.WorkflowRunResult;
import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.JsonNode;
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

/**
 * Manual trigger for the demo workflows. The body is the initial handoff, for example
 * {@code {"target_workload":"payments","alert_fingerprint":"abc"}}.
 * 200 the run finished (SUCCEEDED, NO_ACTION or SKIPPED_DUPLICATE), 502 a step failed, 404 no such demo.
 */
@Path("/api/orchestrator/demo")
@Produces(MediaType.APPLICATION_JSON)
public class OrchestratorResource {

    @Inject
    WorkflowOrchestrator orchestrator;

    @POST
    @Path("/{n}")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response run(@PathParam("n") String n, JsonNode input) {
        if (!n.equals("1") && !n.equals("2")) {
            return error(404, "No such demo '" + n + "' (expected 1 or 2)");
        }
        try {
            WorkflowRunResult result = orchestrator.run("DEMO_" + n, input);
            return Response.status(result.status() == RunStatus.FAILED ? 502 : 200).entity(result).build();
        } catch (OrchestratorException e) {
            return error(400, e.getMessage());
        } catch (SpecException e) {
            return error(500, e.getMessage());
        }
    }

    private static Response error(int status, String message) {
        return Response.status(status).entity(Map.of("error", message, "details", List.of())).build();
    }
}
