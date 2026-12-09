package com.causa.app.mcp;

/** The MCP server is not configured, not reachable, or the call failed at transport level. */
public class McpUnavailableException extends RuntimeException {
    public McpUnavailableException(String message) {
        super(message);
    }

    public McpUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
