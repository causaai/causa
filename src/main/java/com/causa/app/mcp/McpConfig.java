package com.causa.app.mcp;

import java.time.Duration;
import java.util.Map;

/** MCP servers by name, read from mcp.json (see {@link McpJsonConfig}). */
public interface McpConfig {

    Map<String, Server> servers();

    interface Server {
        /** Streamable HTTP endpoint, e.g. http://localhost:8765/mcp */
        String url();

        Duration timeout();

        default Map<String, String> headers() {
            return Map.of();
        }
    }
}
