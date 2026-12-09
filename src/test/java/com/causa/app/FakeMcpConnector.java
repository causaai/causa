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

    @Override
    public List<ToolSpecification> listTools(String server) {
        if (down) {
            throw new McpUnavailableException("Cannot connect to MCP server '" + server + "'");
        }
        return List.of("say_hello", "list_greetings", "set_greeting", "delete_greeting").stream()
                .map(n -> ToolSpecification.builder().name(n).description(n).build()).toList();
    }

    @Override
    public ToolResult callTool(String server, String tool, String argumentsJson) {
        if (down) {
            throw new McpUnavailableException("Cannot connect to MCP server '" + server + "'");
        }
        received.add(server + "." + tool + " " + argumentsJson);
        return new ToolResult(false, tool.equals("say_hello") ? "Hello, Ada! Nice to meet you." : "ok");
    }
}
