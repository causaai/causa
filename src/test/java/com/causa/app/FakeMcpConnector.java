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
        java.util.List<String> names = new java.util.ArrayList<>(server.equals("github")
                ? List.of(
                    "issue_read", "get_file_contents", "search_code", "list_commits", "get_commit",
                    "list_branches", "list_pull_requests", "search_pull_requests", "pull_request_read",
                    "actions_list", "actions_get", "get_job_logs", "create_branch", "push_files",
                    "create_pull_request", "add_issue_comment", "merge_pull_request", "delete_branch")
                : List.of("say_hello", "list_greetings", "set_greeting", "delete_greeting"));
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
        if (server.equals("github")) {
            String repoPath = argument(argumentsJson, "owner", "example-org") + "/"
                    + argument(argumentsJson, "repo", "sample-app");
            String issueNum = "1";
            if (argumentsJson.contains("\"issue_number\":2") || argumentsJson.contains("\"issue_number\": 2")
                    || argumentsJson.contains("/issues/2")) {
                issueNum = "2";
            }
            String finalIssueNum = issueNum;
            String res = switch (tool) {
                case "issue_read" -> "{\"url\":\"https://github.com/" + repoPath + "/issues/" + finalIssueNum + "\",\"body\":\"RCA report\"}";
                case "get_file_contents" -> argumentsJson.contains("yaml") || argumentsJson.contains("manifests")
                        ? "apiVersion: apps/v1\nkind: Deployment\nmetadata:\n  name: quarkus-perf\nspec:\n  template:\n    spec:\n      containers:\n      - limits:\n          memory: 1Gi"
                        : "package ai.causa;\npublic class AccountRepository {}";
                case "create_branch" -> "refs/heads/causa/fix-diag";
                case "push_files" -> "commit sha";
                case "create_pull_request" -> "https://github.com/" + repoPath + "/pull/123";
                case "merge_pull_request" -> "{\"merged\":true}";
                case "list_pull_requests" -> "[]";
                default -> "ok";
            };
            return new ToolResult(false, res);
        }
        String cannedResult = canned.get(server + "." + tool);
        if (cannedResult != null) {
            return new ToolResult(false, cannedResult);
        }
        if (server.equals("github")) {
            String repoPath = argument(argumentsJson, "owner", "example-org") + "/"
                    + argument(argumentsJson, "repo", "sample-app");
            String issueNum = "1";
            if (argumentsJson.contains("\"issue_number\":2") || argumentsJson.contains("\"issue_number\": 2")
                    || argumentsJson.contains("/issues/2")) {
                issueNum = "2";
            }
            String finalIssueNum = issueNum;
            String res = switch (tool) {
                case "issue_read" -> "{\"url\":\"https://github.com/" + repoPath + "/issues/" + finalIssueNum + "\",\"body\":\"RCA report\"}";
                case "get_file_contents" -> argumentsJson.contains("yaml") || argumentsJson.contains("manifests")
                        ? "apiVersion: apps/v1\nkind: Deployment\nmetadata:\n  name: quarkus-perf\nspec:\n  template:\n    spec:\n      containers:\n      - limits:\n          memory: 1Gi"
                        : "package ai.causa;\npublic class AccountRepository {}";
                case "create_branch" -> "refs/heads/causa/fix-diag";
                case "push_files" -> "commit sha";
                case "create_pull_request" -> "https://github.com/" + repoPath + "/pull/123";
                case "merge_pull_request" -> "{\"merged\":true}";
                case "list_pull_requests" -> "[]";
                default -> "ok";
            };
            return new ToolResult(false, res);
        }
        return new ToolResult(false, tool.equals("say_hello") ? "Hello, Ada! Nice to meet you." : "ok");
    }

    /** Reads a string argument from the tool-call JSON so the fake echoes the repo the model asked about. */
    private static String argument(String argumentsJson, String name, String fallback) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + name + "\"\\s*:\\s*\"([^\"]+)\"").matcher(argumentsJson);
        return m.find() ? m.group(1) : fallback;
    }
}
