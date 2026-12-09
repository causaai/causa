package com.causa.agent.mcp;

/** Lets tests in other packages release the MCP clients, since the factory's close hook is package-private. */
public final class McpTestSupport {

    private McpTestSupport() {
    }

    public static void close(McpToolProviderFactory factory) {
        factory.close();
    }
}
