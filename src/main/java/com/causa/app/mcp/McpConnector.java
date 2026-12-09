package com.causa.app.mcp;

import dev.langchain4j.agent.tool.ToolSpecification;
import java.util.List;

/**
 * Raw access to MCP servers. It enforces nothing: permissions are applied by {@link ToolSet},
 * which is the only code that agents use to reach tools.
 */
public interface McpConnector {

    /** Result of a tool invocation. {@code error} is a tool-level error reported by the server. */
    record ToolResult(boolean error, String text) {}

    List<ToolSpecification> listTools(String server);

    ToolResult callTool(String server, String tool, String argumentsJson);
}
