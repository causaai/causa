package com.causa.app;

import com.causa.app.mcp.McpConnector;
import com.causa.app.mcp.McpUnavailableException;
import dev.langchain4j.agent.tool.ToolSpecification;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the real MCP server in Quarkus tests. Advertises the same four tools as the sample
 * server and records every call that actually reaches it, so tests can prove a blocked call never did.
 */
@Alternative
@Priority(1)
@ApplicationScoped
public class FakeMcpConnector implements McpConnector {

    public static final List<String> received = new CopyOnWriteArrayList<>();
    public static volatile boolean down = false;
    /** Servers that are unreachable while the others still answer. */
    public static final java.util.Set<String> downServers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Canned results keyed by "server.tool". A tool without an entry keeps the sample-server behaviour. */
    public static final java.util.Map<String, String> canned = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public List<ToolSpecification> listTools(String server) {
        if (down || downServers.contains(server)) {
            throw new McpUnavailableException("Cannot connect to MCP server '" + server + "'");
        }
        java.util.List<String> names = new java.util.ArrayList<>(
                List.of("say_hello", "list_greetings", "set_greeting", "delete_greeting"));
        canned.keySet().stream().filter(k -> k.startsWith(server + "."))
                .map(k -> k.substring(server.length() + 1)).forEach(names::add);
        return names.stream()
                .map(n -> ToolSpecification.builder().name(n).description(n).build()).toList();
    }

    @Override
    public ToolResult callTool(String server, String tool, String argumentsJson) {
        if (down || downServers.contains(server)) {
            throw new McpUnavailableException("Cannot connect to MCP server '" + server + "'");
        }
        received.add(server + "." + tool + " " + argumentsJson);
        String cannedResult = canned.get(server + "." + tool);
        if (cannedResult != null) {
            return new ToolResult(false, cannedResult);
        }
        return new ToolResult(false, tool.equals("say_hello") ? "Hello, Ada! Nice to meet you." : "ok");
    }
}
