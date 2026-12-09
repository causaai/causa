package com.causa.agent.mcp;

import com.causa.agent.config.AgentRuntimeConfig;
import com.causa.agent.registry.Agent;
import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.http.StreamableHttpMcpTransport;
import dev.langchain4j.service.tool.ToolProvider;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.ConfigProvider;
import org.jboss.logging.Logger;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds MCP clients for an agent and exposes them as one {@link ToolProvider}.
 * <p>
 * Server URLs come from {@link AgentRuntimeConfig#mcp()} (deployment config). {@code agent.yaml} only names the
 * server, the credential reference and the allowed tools. The provider is filtered per client, so an agent never
 * sees a tool that is not listed in its {@code permissions}. A server with no permissions exposes no tools.
 */
@ApplicationScoped
public class McpToolProviderFactory {

    private static final Logger LOG = Logger.getLogger(McpToolProviderFactory.class);

    private final AgentRuntimeConfig config;
    private final List<McpClient> clients = new ArrayList<>();

    @Inject
    public McpToolProviderFactory(AgentRuntimeConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * @return a provider for the agent's MCP servers, or empty if the agent declares none
     */
    public Optional<ToolProvider> create(List<Agent.McpServerConfig> servers) {
        if (servers == null || servers.isEmpty()) {
            return Optional.empty();
        }

        Map<String, Set<String>> allowedByServer = servers.stream().collect(Collectors.toMap(
                Agent.McpServerConfig::name,
                s -> Set.copyOf(s.getAllowedTools())));

        List<McpClient> built = new ArrayList<>();
        for (Agent.McpServerConfig server : servers) {
            built.add(buildClient(server));
        }
        synchronized (clients) {
            clients.addAll(built);
        }

        ToolProvider provider = McpToolProvider.builder()
                .mcpClients(built)
                .failIfOneServerFails(true)
                .filter((client, tool) -> allowedByServer
                        .getOrDefault(client.key(), Collections.emptySet())
                        .contains(tool.name()))
                .build();
        return Optional.of(provider);
    }

    private McpClient buildClient(Agent.McpServerConfig server) {
        AgentRuntimeConfig.McpServer endpoint = config.mcp().get(server.name());
        if (endpoint == null) {
            throw new IllegalStateException("No URL configured for MCP server '" + server.name()
                    + "'. Set causa.agent.mcp." + server.name() + ".url");
        }

        Duration timeout = Duration.ofSeconds(endpoint.timeoutSec());
        StreamableHttpMcpTransport.Builder transport = new StreamableHttpMcpTransport.Builder()
                .url(endpoint.url())
                .timeout(timeout);

        resolveCredential(server.credentialRef())
                .ifPresent(token -> transport.customHeaders(Map.of("Authorization", "Bearer " + token)));

        return new DefaultMcpClient.Builder()
                .key(server.name())
                .transport(transport.build())
                .toolExecutionTimeout(timeout)
                .cacheToolList(true)
                .build();
    }

    /** {@code credentialRef} is a name only. The value comes from the environment or a mounted Secret. */
    private Optional<String> resolveCredential(String credentialRef) {
        if (credentialRef == null || credentialRef.isBlank()) {
            return Optional.empty();
        }
        Optional<String> value = ConfigProvider.getConfig().getOptionalValue(credentialRef, String.class)
                .filter(v -> !v.isBlank());
        if (value.isEmpty()) {
            throw new IllegalStateException("Credential '" + credentialRef + "' is not set");
        }
        return value;
    }

    @PreDestroy
    void close() {
        synchronized (clients) {
            for (McpClient client : clients) {
                try {
                    client.close();
                } catch (Exception e) {
                    LOG.warnf("Failed to close MCP client '%s'", client.key());
                }
            }
            clients.clear();
        }
    }
}
