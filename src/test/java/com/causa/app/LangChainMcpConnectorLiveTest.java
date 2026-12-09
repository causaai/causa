package com.causa.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.mcp.LangChainMcpConnector;
import com.causa.app.mcp.McpConfig;
import com.causa.app.mcp.McpConnector;
import com.causa.app.mcp.McpUnavailableException;
import dev.langchain4j.agent.tool.ToolSpecification;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Talks to the real sample server in samples/hello-mcp-server. Skipped when it is not running:
 *   cd samples/hello-mcp-server && uv run server.py
 */
class LangChainMcpConnectorLiveTest {

    private static final int PORT = 8765;

    private static McpConfig config(String url) {
        McpConfig.Server server = new McpConfig.Server() {
            public String url() { return url; }
            public Duration timeout() { return Duration.ofSeconds(5); }
        };
        return () -> Map.of("hello", server);
    }

    private static boolean serverIsUp() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", PORT), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void listsAndCallsToolsOnTheSampleServer() {
        Assumptions.assumeTrue(serverIsUp(), "sample MCP server not running on :" + PORT);
        LangChainMcpConnector c = new LangChainMcpConnector(config("http://127.0.0.1:" + PORT + "/mcp"));
        try {
            Set<String> names = c.listTools("hello").stream().map(ToolSpecification::name).collect(Collectors.toSet());
            assertEquals(Set.of("say_hello", "list_greetings", "set_greeting", "delete_greeting"), names);

            McpConnector.ToolResult r = c.callTool("hello", "say_hello", "{\"name\":\"Grace\"}");
            assertFalse(r.error());
            assertTrue(r.text().contains("Grace"), r.text());

            assertThrows(McpUnavailableException.class, () -> c.listTools("other"));
        } finally {
            c.shutdown();
        }
    }

    @Test
    void unreachableServerIsReportedAsUnavailable() {
        LangChainMcpConnector c = new LangChainMcpConnector(config("http://127.0.0.1:1/mcp"));
        McpUnavailableException e = assertThrows(McpUnavailableException.class, () -> c.listTools("hello"));
        assertTrue(e.getMessage().contains("hello"), e.getMessage());
    }
}
