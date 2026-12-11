package com.causa.app.mcp;

import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * MCP servers from mcp.json, in the usual "mcpServers" format:
 * <pre>
 * { "mcpServers": { "hello": { "url": "${HELLO_MCP_URL:-http://localhost:8765/mcp}", "timeout": 10 } } }
 * </pre>
 * Only streamable HTTP servers (a "url") are supported; "timeout" is in seconds (default 10).
 * "${NAME}" and "${NAME:-default}" are resolved via MicroProfile Config (env vars, system properties,
 * application.properties, .env); NAME may be an env-style name or a dotted property key.
 * The file is the classpath resource /mcp.json, or the file named by causa.mcp.config-file
 * (environment variable CAUSA_MCP_CONFIG_FILE) when set.
 */
@ApplicationScoped
public class McpJsonConfig implements McpConfig {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern VAR = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.\\-]*)(?::-([^}]*))?}");
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

    @ConfigProperty(name = "causa.mcp.config-file")
    Optional<String> configFile;

    private volatile Map<String, Server> servers = Map.of();

    @PostConstruct
    void load() {
        String text;
        String source = "classpath:mcp.json";
        Optional<String> configured = configFile.filter(f -> !f.isBlank());
        try {
            if (configured.isPresent()) {
                source = configured.get();
                if (source.startsWith("classpath:")) {
                    String resourcePath = source.substring("classpath:".length());
                    try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resourcePath)) {
                        if (in == null) {
                            throw new SpecException("Resource not found on classpath: " + source);
                        }
                        text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                } else if (Files.exists(Path.of(source))) {
                    text = Files.readString(Path.of(source));
                } else {
                    try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(source)) {
                        if (in != null) {
                            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                        } else {
                            text = Files.readString(Path.of(source));
                        }
                    }
                }
            } else {
                try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream("mcp.json")) {
                    if (in == null) {
                        throw new SpecException("mcp.json not found on the classpath (or set causa.mcp.config-file)");
                    }
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        } catch (IOException e) {
            throw new SpecException("Cannot read mcp.json from " + source + ": " + e.getMessage(), e);
        }
        try {
            servers = parse(text, McpJsonConfig::lookup);
        } catch (SpecException e) {
            throw new SpecException(source + ": " + e.getMessage(), e);
        }
    }

    /**
     * Resolves a placeholder through MicroProfile Config, which covers environment variables, system properties,
     * application.properties and .env. So ${GITHUB_TOKEN} still reads the env var, and ${causa.mcp.github.token}
     * reads application.properties.
     */
    private static String lookup(String name) {
        return ConfigProvider.getConfig().getOptionalValue(name, String.class).orElse(null);
    }

    @Override
    public Map<String, Server> servers() {
        return servers;
    }

    public static Map<String, Server> parse(String json, Function<String, String> env) {
        JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (IOException e) {
            throw new SpecException("invalid JSON: " + e.getMessage(), e);
        }
        JsonNode entries = root == null ? null : root.get("mcpServers");
        if (entries == null || !entries.isObject()) {
            throw new SpecException("\"mcpServers\" object is required");
        }
        Map<String, Server> result = new LinkedHashMap<>();
        entries.fields().forEachRemaining(e -> result.put(e.getKey(), server(e.getKey(), e.getValue(), env)));
        return Collections.unmodifiableMap(result);
    }

    private static Server server(String name, JsonNode node, Function<String, String> env) {
        if (node.has("command")) {
            throw new SpecException("mcp server '" + name + "': stdio servers (\"command\") are not supported, use \"url\"");
        }
        String type = node.path("type").asText("");
        if (!type.isEmpty() && !type.equals("http") && !type.equals("streamable-http")) {
            throw new SpecException("mcp server '" + name + "': unsupported type '" + type
                    + "' (supported: streamable-http)");
        }
        String rawUrl = node.path("url").asText("");
        if (rawUrl.isBlank()) {
            throw new SpecException("mcp server '" + name + "': \"url\" is required");
        }
        String url = substitute(name, rawUrl, env);
        JsonNode t = node.get("timeout");
        if (t != null && !(t.isNumber() && t.asDouble() > 0)) {
            throw new SpecException("mcp server '" + name + "': \"timeout\" must be a positive number of seconds");
        }
        Duration timeout = t == null ? DEFAULT_TIMEOUT : Duration.ofMillis((long) (t.asDouble() * 1000));
        Map<String, String> headers = headers(name, node.get("headers"), env);
        return new Server() {
            public String url() { return url; }
            public Duration timeout() { return timeout; }
            public Map<String, String> headers() { return headers; }
        };
    }

    /** Optional "headers": { "Authorization": "Bearer ${GITHUB_TOKEN}" }; values get the same ${ENV} substitution as the url. */
    private static Map<String, String> headers(String name, JsonNode node, Function<String, String> env) {
        if (node == null || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw new SpecException("mcp server '" + name + "': \"headers\" must be an object of string values");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        node.fields().forEachRemaining(h -> {
            if (!h.getValue().isTextual()) {
                throw new SpecException("mcp server '" + name + "': header '" + h.getKey() + "' must be a string");
            }
            headers.put(h.getKey(), substitute(name, h.getValue().asText(), env));
        });
        return Map.copyOf(headers);
    }

    private static String substitute(String name, String value, Function<String, String> env) {
        Matcher m = VAR.matcher(value);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String v = env.apply(m.group(1));
            if (v == null || v.isEmpty()) {
                v = m.group(2);
            }
            if (v == null) {
                throw new SpecException("mcp server '" + name + "': config property / environment variable " + m.group(1)
                        + " is not set (use ${" + m.group(1) + ":-default} to give it a default)");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(v));
        }
        m.appendTail(out);
        return out.toString();
    }
}
