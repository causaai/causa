package com.causa.app.api;

import com.causa.app.agent.AgentInputException;
import com.causa.app.agent.AgentInstance;
import com.causa.app.agent.AgentOutputException;
import com.causa.app.agent.AgentRegistry;
import com.causa.app.agent.AgentResult;
import com.causa.app.mcp.McpUnavailableException;
import com.causa.app.mcp.ToolCallRecord;
import com.causa.app.mcp.ToolSet;
import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;

@Path("/api/agents")
@Produces(MediaType.APPLICATION_JSON)
public class AgentResource {

    @Inject
    AgentRegistry registry;

    /** Raw tool endpoints let you exercise the permission policy without an LLM. Off unless enabled. */
    @ConfigProperty(name = "causa.demo.tool-endpoints", defaultValue = "false")
    boolean demoToolEndpoints;

    @GET
    public Map<String, AgentRegistry.Status> list() {
        return registry.statuses();
    }

    @POST
    @Path("/reload")
    public Map<String, AgentRegistry.Status> reload() {
        return registry.reload();
    }

    @POST
    @Path("/{id}/run")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response run(@PathParam("id") String id, JsonNode input) {
        AgentInstance agent = registry.find(id).orElse(null);
        if (agent == null) {
            return error(404, "Agent '" + id + "' is not available", List.of());
        }
        try {
            AgentResult result = agent.run(input);
            return Response.ok(result).build();
        } catch (AgentInputException e) {
            return error(400, "Invalid input", e.errors());
        } catch (AgentOutputException e) {
            return error(422, "Model output failed validation", e.errors());
        } catch (RuntimeException e) {
            return error(502, "Model call failed: " + e.getMessage(), List.of());
        }
    }

    /** Every tool the agent's MCP servers advertise, with the agent's permission decision for each. */
    @GET
    @Path("/{id}/tools")
    public Response tools(@PathParam("id") String id) {
        if (!demoToolEndpoints) {
            return error(404, "Demo tool endpoints are disabled (causa.demo.tool-endpoints=false)", List.of());
        }
        AgentInstance agent = registry.find(id).orElse(null);
        if (agent == null) {
            return error(404, "Agent '" + id + "' is not available", List.of());
        }
        try {
            return Response.ok(agent.newToolSet().inventory()).build();
        } catch (McpUnavailableException e) {
            return error(502, e.getMessage(), List.of());
        }
    }

    /**
     * Calls one tool exactly as the agent's tool loop would: through the agent's policy and limits.
     * 200 executed, 403 blocked by policy, 502 the MCP server failed.
     */
    @POST
    @Path("/{id}/tools/call")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response callTool(@PathParam("id") String id, ToolCallRequest request) {
        if (!demoToolEndpoints) {
            return error(404, "Demo tool endpoints are disabled (causa.demo.tool-endpoints=false)", List.of());
        }
        AgentInstance agent = registry.find(id).orElse(null);
        if (agent == null) {
            return error(404, "Agent '" + id + "' is not available", List.of());
        }
        if (request == null || request.server() == null || request.tool() == null) {
            return error(400, "server and tool are required", List.of());
        }
        ToolSet tools = agent.newToolSet();
        tools.invoke("demo-1", request.server(), request.tool(),
                request.arguments() == null ? "{}" : request.arguments().toString());
        ToolCallRecord record = tools.trace().get(0);
        int status = switch (record.outcome()) {
            case "executed" -> 200;
            case "blocked" -> 403;
            default -> 502;
        };
        return Response.status(status).entity(record).build();
    }

    public record ToolCallRequest(String server, String tool, JsonNode arguments) {}

    private static Response error(int status, String message, List<String> details) {
        return Response.status(status).entity(Map.of("error", message, "details", details)).build();
    }
}
