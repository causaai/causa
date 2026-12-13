package com.causa.app.mcp;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.exception.ToolArgumentsException;
import dev.langchain4j.exception.ToolExecutionException;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.http.StreamableHttpMcpTransport;
import dev.langchain4j.service.tool.ToolExecutionResult;
import io.quarkus.arc.DefaultBean;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.jboss.logging.Logger;

/**
 * LangChain4j MCP clients over Streamable HTTP, one per server, connected lazily so the app can
 * start before the MCP server is up. A client that fails is dropped and reconnected on next use.
 */
@ApplicationScoped
@DefaultBean
public class LangChainMcpConnector implements McpConnector {

    private static final Logger LOG = Logger.getLogger(LangChainMcpConnector.class);

    private final McpConfig config;
    private final Map<String, McpClient> clients = new ConcurrentHashMap<>();

    @Inject
    public LangChainMcpConnector(McpConfig config) {
        this.config = config;
    }

    @Override
    public List<ToolSpecification> listTools(String server) {
        return withClient(server, McpClient::listTools);
    }

    @Override
    public ToolResult callTool(String server, String tool, String argumentsJson) {
        return withClient(server, client -> {
            try {
                ToolExecutionResult r = client.executeTool(ToolExecutionRequest.builder()
                        .name(tool)
                        .arguments(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson)
                        .build());
                return new ToolResult(r.isError(), r.resultText());
            } catch (ToolExecutionException | ToolArgumentsException e) {
                // The server answered: the tool failed (e.g. GitHub 403, also McpApplicationErrorException, a subclass)
                // or rejected the arguments.
                // That is a result for the model, not a broken connection, so the client is kept.
                return new ToolResult(true, rootMessage(e));
            }
        });
    }

    private <T> T withClient(String server, Function<McpClient, T> action) {
        McpConfig.Server cfg = config.servers().get(server);
        if (cfg == null) {
            throw new McpUnavailableException("MCP server '" + server + "' is not configured");
        }
        McpClient client;
        try {
            client = clients.computeIfAbsent(server, s -> connect(s, cfg));
        } catch (RuntimeException e) {
            throw new McpUnavailableException("Cannot connect to MCP server '" + server + "' at " + cfg.url()
                    + ": " + rootMessage(e), e);
        }
        try {
            return action.apply(client);
        } catch (RuntimeException e) {
            if (clients.remove(server, client)) {
                LOG.warnf("Retired MCP client for '%s' after failure (not closed — other calls may still be in flight)", server);
            }
            throw new McpUnavailableException("MCP server '" + server + "' call failed: " + rootMessage(e), e);
        }
    }

    private static McpClient connect(String server, McpConfig.Server cfg) {
        StreamableHttpMcpTransport.Builder tb = StreamableHttpMcpTransport.builder()
                .url(cfg.url())
                .timeout(cfg.timeout());
        if (!cfg.headers().isEmpty()) {
            tb.customHeaders(cfg.headers());
        }
        StreamableHttpMcpTransport transport = tb.build();
        McpClient client = DefaultMcpClient.builder()
                .key(server)
                .clientName("causa-app")
                .transport(transport)
                .initializationTimeout(cfg.timeout())
                .toolExecutionTimeout(cfg.timeout())
                .cacheToolList(false)
                .build();
        // Warm-up: some servers (e.g. the hosted GitHub MCP) answer 400 to tool calls from a LangChain4j client
        // that has not listed tools yet, which would break every call after a reconnect.
        try {
            client.listTools();
        } catch (RuntimeException e) {
            close(client);
            throw e;
        }
        LOG.infof("Connected to MCP server '%s' at %s", server, cfg.url());
        return client;
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
    }

    private static void close(McpClient client) {
        try {
            client.close();
        } catch (Exception ignored) {
            // best effort
        }
    }

    @PreDestroy
    public void shutdown() {
        clients.values().forEach(LangChainMcpConnector::close);
        clients.clear();
    }
}
