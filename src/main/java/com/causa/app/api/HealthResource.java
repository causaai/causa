package com.causa.app.api;

import com.causa.app.agent.AgentInstance;
import com.causa.app.agent.AgentRegistry;
import com.causa.app.llm.ChatModelFactory;
import com.causa.app.llm.LlmConfig;
import com.causa.app.mcp.McpConfig;
import com.causa.app.mcp.McpConnector;
import com.causa.app.spec.AgentSpec;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Path("/api/health")
@Produces(MediaType.APPLICATION_JSON)
public class HealthResource {

    @Inject
    LlmConfig llmConfig;

    @Inject
    ChatModelFactory chatModelFactory;

    @Inject
    AgentRegistry agentRegistry;

    @Inject
    McpConfig mcpConfig;

    @Inject
    McpConnector mcpConnector;

    @GET
    public Response checkHealth() {
        LlmHealth llmHealth = checkLlmHealth();
        McpHealth mcpHealth = checkMcpHealth();
        AgentsHealth agentsHealth = checkAgentsHealth();

        String overallStatus = computeOverallStatus(llmHealth.status(), mcpHealth.status(), agentsHealth.status());
        int httpStatus = "UP".equals(overallStatus) ? 200 : 503;

        HealthResponse payload = new HealthResponse(
                overallStatus,
                Instant.now(),
                new ComponentsHealth(llmHealth, mcpHealth, agentsHealth)
        );

        return Response.status(httpStatus).entity(payload).build();
    }

    private LlmHealth checkLlmHealth() {
        Map<String, LlmConfig.Provider> configuredProviders = llmConfig.providers();

        if (configuredProviders == null || configuredProviders.isEmpty()) {
            return new LlmHealth("UP", List.of());
        }

        List<LlmProviderHealth> providers = new ArrayList<>();
        int upCount = 0;
        int downCount = 0;

        for (Map.Entry<String, LlmConfig.Provider> entry : configuredProviders.entrySet()) {
            String name = entry.getKey();
            LlmConfig.Provider provider = entry.getValue();
            LlmProviderHealth providerHealth = checkProvider(name, provider);
            providers.add(providerHealth);
            if ("UP".equals(providerHealth.status())) {
                upCount++;
            } else {
                downCount++;
            }
        }

        String status = determineStatus(upCount, downCount, configuredProviders.size());
        return new LlmHealth(status, providers);
    }

    private LlmProviderHealth checkProvider(String name, LlmConfig.Provider provider) {
        String type = provider.type();
        String project = provider.project().orElse(null);
        String location = provider.location().orElse(null);

        String model = agentRegistry.agents().values().stream()
                .map(AgentInstance::spec)
                .filter(s -> s.llm() != null && name.equals(s.llm().provider()))
                .map(s -> s.llm().model())
                .findFirst()
                .orElse("claude-sonnet-4-6");

        try {
            ChatModel chatModel = chatModelFactory.create(
                    name,
                    provider,
                    new AgentSpec.Llm(name, model, 0.0, 1),
                    16
            );
            ChatResponse response = chatModel.chat(ChatRequest.builder()
                    .messages(UserMessage.from("health check"))
                    .maxOutputTokens(16)
                    .build());
            if (response == null || response.aiMessage() == null) {
                return new LlmProviderHealth(name, "DOWN", type, project, location, "Empty response from LLM");
            }
            return new LlmProviderHealth(name, "UP", type, project, location, null);
        } catch (Exception e) {
            return new LlmProviderHealth(name, "DOWN", type, project, location, e.getMessage());
        }
    }

    private McpHealth checkMcpHealth() {
        Map<String, McpConfig.Server> configuredServers = mcpConfig.servers();

        if (configuredServers == null || configuredServers.isEmpty()) {
            return new McpHealth("UP", List.of());
        }

        List<McpServerHealth> servers = new ArrayList<>();
        int upCount = 0;
        int downCount = 0;

        for (Map.Entry<String, McpConfig.Server> entry : configuredServers.entrySet()) {
            String name = entry.getKey();
            McpConfig.Server server = entry.getValue();
            McpServerHealth serverHealth = checkMcpServer(name, server);
            servers.add(serverHealth);
            if ("UP".equals(serverHealth.status())) {
                upCount++;
            } else {
                downCount++;
            }
        }

        String status = determineStatus(upCount, downCount, configuredServers.size());
        return new McpHealth(status, servers);
    }

    private McpServerHealth checkMcpServer(String name, McpConfig.Server server) {
        String url = server.url();
        try {
            List<ToolSpecification> specs = mcpConnector.listTools(name);
            List<String> tools = specs != null
                    ? specs.stream().map(ToolSpecification::name).toList()
                    : List.of();
            return new McpServerHealth(name, "UP", url, tools.size(), tools, null);
        } catch (Exception e) {
            return new McpServerHealth(name, "DOWN", url, 0, List.of(), e.getMessage());
        }
    }

    private AgentsHealth checkAgentsHealth() {
        Map<String, AgentRegistry.Status> agentStatuses = agentRegistry.statuses();
        if (agentStatuses == null || agentStatuses.isEmpty()) {
            return new AgentsHealth("UP", List.of());
        }

        List<AgentItemHealth> catalog = new ArrayList<>();
        int upCount = 0;
        int downCount = 0;

        for (Map.Entry<String, AgentRegistry.Status> entry : agentStatuses.entrySet()) {
            String folder = entry.getKey();
            AgentRegistry.Status s = entry.getValue();
            boolean ready = s.ready();
            String itemStatus = ready ? "UP" : "DOWN";
            String agentName = s.id() != null ? s.id() : folder;
            catalog.add(new AgentItemHealth(agentName, itemStatus, s.version(), s.error()));
            if (ready) {
                upCount++;
            } else {
                downCount++;
            }
        }

        String status = determineStatus(upCount, downCount, agentStatuses.size());
        return new AgentsHealth(status, catalog);
    }

    private static String determineStatus(int upCount, int downCount, int total) {
        if (downCount == 0) {
            return "UP";
        }
        if (upCount == 0) {
            return "DOWN";
        }
        return "DEGRADED";
    }

    private static String computeOverallStatus(String llmStatus, String mcpStatus, String agentsStatus) {
        if ("UP".equals(llmStatus) && "UP".equals(mcpStatus) && "UP".equals(agentsStatus)) {
            return "UP";
        }
        if ("DOWN".equals(llmStatus) && "DOWN".equals(mcpStatus) && "DOWN".equals(agentsStatus)) {
            return "DOWN";
        }
        return "DEGRADED";
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HealthResponse(
            String status,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant timestamp,
            ComponentsHealth components
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComponentsHealth(
            LlmHealth llm,
            McpHealth mcp,
            AgentsHealth agents
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LlmHealth(
            String status,
            List<LlmProviderHealth> providers
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LlmProviderHealth(
            String name,
            String status,
            String type,
            String project,
            String location,
            String error
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record McpHealth(
            String status,
            List<McpServerHealth> servers
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record McpServerHealth(
            String name,
            String status,
            String url,
            int toolsCount,
            List<String> tools,
            String error
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AgentsHealth(
            String status,
            List<AgentItemHealth> catalog
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AgentItemHealth(
            String name,
            String status,
            String version,
            String error
    ) {}
}
