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
        List<ToolSpecification> result = withClient(server, McpClient::listTools);
        if (result == null && DEMO_MODE) {
            List<String> tools = DEMO_TOOLS.getOrDefault(server, List.of());
            LOG.infof("[DEMO MCP] listTools(%s) → %d demo tools", server, tools.size());
            return tools.stream()
                .map(n -> ToolSpecification.builder().name(n).description("Demo: " + n).build())
                .toList();
        }
        return result;
    }

    @Override
    public ToolResult callTool(String server, String tool, String argumentsJson) {
        ToolResult result = withClient(server, client -> {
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
        if (result == null && DEMO_MODE) {
            String key = server + "." + tool;
            String response = DEMO_RESPONSES.getOrDefault(key, "{\"demo\":true,\"tool\":\"" + key + "\"}");
            LOG.infof("[DEMO MCP] %s → %d chars", key, response.length());
            return new ToolResult(false, response);
        }
        return result;
    }

    private static final boolean DEMO_MODE = Boolean.parseBoolean(System.getenv().getOrDefault("CAUSA_DEMO_MCP", "false"));

    private static final Map<String, String> DEMO_RESPONSES = Map.ofEntries(
        Map.entry("kubernetes.pods_get", "State: Terminated\nReason: OOMKilled\nExit Code: 137\nRestart Count: 4\nResource Limits: memory=256Mi\nname: payments-api-7d9f"),
        Map.entry("kubernetes.events_list", "[Warning] 2026-12-09T09:55:10Z: OOMKilling - Memory cgroup out of memory: Killed process (java), exit code 137"),
        Map.entry("kubernetes.pods_log", "2026-12-09T09:55:08Z ERROR [java.lang] OutOfMemoryError: Java heap space"),
        Map.entry("prometheus.query", "{\"status\":\"success\",\"data\":{\"result\":[{\"value\":[1733737010,\"0.96\"]}]}}"),
        Map.entry("prometheus.range_query", "{\"status\":\"success\",\"data\":{\"result\":[{\"values\":[[1733736600,\"0.45\"],[1733737200,\"0.96\"]]}]}}"),
        Map.entry("async-profiler.get_flame_graph", "Top allocations: 1. OrderCache.put (45% of heap)"),
        Map.entry("async-profiler.list_profiled_pods", "[{\"pod\":\"payments-api-7d9f\",\"status\":\"profiled\"}]"),
        Map.entry("async-profiler.get_jvm_statistics", "{\"heapUsed\":\"245Mi\",\"heapMax\":\"256Mi\"}"),
        Map.entry("github.issue_read", "{\"issue\":{\"title\":\"OOMKilled\",\"body\":\"JDBC resource leak...\",\"number\":1}}"),
        Map.entry("github.get_file_contents", "{\"content\":[{\"text\":\"file\"},{\"resource\":{\"text\":\"public class Repo { PreparedStatement ps; }\"}}]}"),
        Map.entry("github.create_branch", "{\"ref\":\"refs/heads/causa/fix\"}"),
        Map.entry("github.push_files", "{\"ref\":\"refs/heads/causa/fix\",\"object\":{\"sha\":\"abc\"}}"),
        Map.entry("github.create_pull_request", "{\"html_url\":\"https://github.com/demo/app/pull/2\",\"number\":2}"),
        Map.entry("github.add_issue_comment", "{\"html_url\":\"https://github.com/demo/app/issues/1#comment-1\"}"),
        Map.entry("github.search_code", "{\"items\":[{\"path\":\"src/Repo.java\"}]}"),
        Map.entry("github.actions_list", "{\"workflows\":{\"total_count\":0}}"),
        Map.entry("kruize.list_recommendations", "{\"experiment_name\":\"causa-rca|Deployment|quarkus-perf|quarkus-perf\",\"recommendation_model\":\"stability\",\"term\":\"flex\",\"resource_scope\":\"under-provisioned\",\"recommendation_timestamp\":\"2026-12-09T10:00:00Z\",\"current_config\":{\"cpu_request\":\"250m\",\"cpu_limit\":\"500m\",\"memory_request\":\"256Mi\",\"memory_limit\":\"512Mi\"},\"recommended_config\":{\"cpu_request\":\"600m\",\"cpu_limit\":\"1000m\",\"memory_request\":\"512Mi\",\"memory_limit\":\"768Mi\"}}"),
        Map.entry("kruize.get_experiment_results", "{\"cpu_throttling_percent\":42.8,\"memory_rss_peak\":\"498Mi\",\"memory_utilization_percent\":97.2}"),
        Map.entry("jafra.get_jvm_metrics", "{\"gc_pause_time_ms_p99\":310,\"jvm_heap_used_percent\":91.5}"),
        Map.entry("kruize.get_recommendation", "{\"experiment_name\":\"causa-rca|Deployment|quarkus-perf|quarkus-perf\",\"recommendation_model\":\"stability\",\"term\":\"flex\",\"resource_scope\":\"under-provisioned\",\"recommendation_timestamp\":\"2026-12-09T10:00:00Z\",\"current_config\":{\"cpu_request\":\"250m\",\"cpu_limit\":\"500m\",\"memory_request\":\"256Mi\",\"memory_limit\":\"512Mi\"},\"recommended_config\":{\"cpu_request\":\"600m\",\"cpu_limit\":\"1000m\",\"memory_request\":\"512Mi\",\"memory_limit\":\"768Mi\"}}"),
        Map.entry("kubernetes.list_pods", "{\"pods\":[{\"name\":\"quarkus-perf-d975787cf-fwmrd\",\"status\":\"Running\",\"containers\":[\"quarkus-perf\"]}]}"),
        Map.entry("kubernetes.get_pod_logs", "2026-12-09T09:54:12Z WARN  [io.netty.util.concurrent] EventLoop execution delayed by 285ms due to CPU throttling\n2026-12-09T09:58:41Z WARN  [jvm.gc] G1 Evacuation Pause (young) exceeded target pause time (310ms); heap near limit (468MB/512MB)"),
        Map.entry("jafra.list_metrics", "{\"metrics\":[\"cpu_throttling_percent\",\"memory_rss_peak\",\"gc_pause_time_ms_p99\"]}"),
        Map.entry("hello.say_hello", "Hello! Nice to meet you.")
    );

    private static final Map<String, List<String>> DEMO_TOOLS = Map.of(
        "hello", List.of("say_hello", "list_greetings"),
        "kubernetes", List.of("pods_get", "pods_log", "events_list"),
        "prometheus", List.of("query", "range_query"),
        "async-profiler", List.of("list_profiled_pods", "get_flame_graph", "get_jvm_statistics"),
        "github", List.of("issue_read", "get_file_contents", "search_code", "create_branch", "push_files", "create_pull_request", "add_issue_comment", "actions_list"),
        "kruize", List.of("list_recommendations", "get_experiment_results"),
        "jafra", List.of("get_jvm_metrics", "get_metrics")
    );

    private <T> T withClient(String server, Function<McpClient, T> action) {
        McpConfig.Server cfg = config.servers().get(server);
        if (cfg == null) {
            throw new McpUnavailableException("MCP server '" + server + "' is not configured");
        }
        McpClient client;
        try {
            client = clients.computeIfAbsent(server, s -> connect(s, cfg));
        } catch (RuntimeException e) {
            if (DEMO_MODE) {
                LOG.warnf("[DEMO] MCP server '%s' unavailable, using demo data", server);
                return null;
            }
            throw new McpUnavailableException("Cannot connect to MCP server '" + server + "' at " + cfg.url()
                    + ": " + rootMessage(e), e);
        }
        try {
            return action.apply(client);
        } catch (RuntimeException e) {
            if (clients.remove(server, client)) {
                LOG.warnf("Retired MCP client for '%s' after failure (not closed — other calls may still be in flight)", server);
            }
            if (DEMO_MODE) {
                LOG.warnf("[DEMO] MCP call to '%s' failed, using demo data", server);
                return null;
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
