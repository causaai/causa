package com.causa.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.mcp.McpConfig;
import com.causa.app.mcp.McpJsonConfig;
import com.causa.app.spec.SpecException;
import java.time.Duration;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class McpJsonConfigTest {

    private static final Function<String, String> NO_ENV = k -> null;

    private static McpConfig.Server parseOne(String json, Function<String, String> env) {
        return McpJsonConfig.parse(json, env).get("hello");
    }

    @Test
    void readsUrlAndTimeoutInSeconds() {
        McpConfig.Server s = parseOne(
                "{\"mcpServers\":{\"hello\":{\"url\":\"http://localhost:1/mcp\",\"timeout\":2.5}}}", NO_ENV);
        assertEquals("http://localhost:1/mcp", s.url());
        assertEquals(Duration.ofMillis(2500), s.timeout());
    }

    @Test
    void timeoutDefaultsToTenSeconds() {
        assertEquals(Duration.ofSeconds(10), parseOne("{\"mcpServers\":{\"hello\":{\"url\":\"http://x/mcp\"}}}", NO_ENV).timeout());
    }

    @Test
    void environmentVariablesAreSubstitutedWithDefaults() {
        String json = "{\"mcpServers\":{\"hello\":{\"url\":\"${HOST_URL:-http://default/mcp}\"}}}";
        assertEquals("http://default/mcp", parseOne(json, NO_ENV).url());
        assertEquals("http://set/mcp", parseOne(json, Map.of("HOST_URL", "http://set/mcp")::get).url());
    }

    @Test
    void unsetVariableWithoutDefaultIsRejected() {
        SpecException e = assertThrows(SpecException.class,
                () -> parseOne("{\"mcpServers\":{\"hello\":{\"url\":\"${NOPE}\"}}}", NO_ENV));
        assertTrue(e.getMessage().contains("NOPE"), e.getMessage());
    }

    @Test
    void headersAreOptionalAndSubstitutedFromTheEnvironment() {
        assertTrue(parseOne("{\"mcpServers\":{\"hello\":{\"url\":\"http://x/mcp\"}}}", NO_ENV).headers().isEmpty());
        String json = "{\"mcpServers\":{\"hello\":{\"url\":\"http://x/mcp\","
                + "\"headers\":{\"Authorization\":\"Bearer ${TOKEN}\",\"X-MCP-Toolsets\":\"repos,issues\"}}}}";
        Map<String, String> headers = parseOne(json, Map.of("TOKEN", "abc")::get).headers();
        assertEquals(Map.of("Authorization", "Bearer abc", "X-MCP-Toolsets", "repos,issues"), headers);
        assertThrows(SpecException.class, () -> parseOne(json, NO_ENV));
    }

    @Test
    void rejectsMalformedHeaders() {
        assertThrows(SpecException.class,
                () -> parseOne("{\"mcpServers\":{\"hello\":{\"url\":\"http://x/mcp\",\"headers\":[\"a\"]}}}", NO_ENV));
        assertThrows(SpecException.class,
                () -> parseOne("{\"mcpServers\":{\"hello\":{\"url\":\"http://x/mcp\",\"headers\":{\"A\":1}}}}", NO_ENV));
    }

    @Test
    void rejectsStdioServersAndMissingUrl() {
        assertThrows(SpecException.class, () -> parseOne("{\"mcpServers\":{\"hello\":{\"command\":\"x\"}}}", NO_ENV));
        assertThrows(SpecException.class, () -> parseOne("{\"mcpServers\":{\"hello\":{}}}", NO_ENV));
        assertThrows(SpecException.class, () -> McpJsonConfig.parse("{}", NO_ENV));
        assertThrows(SpecException.class, () -> McpJsonConfig.parse("not json", NO_ENV));
    }
}
