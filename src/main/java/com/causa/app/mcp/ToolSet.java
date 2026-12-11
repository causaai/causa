package com.causa.app.mcp;

import com.causa.app.mcp.McpConnector.ToolResult;
import dev.langchain4j.agent.tool.ToolSpecification;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jboss.logging.Logger;

/**
 * The only way an agent reaches MCP tools. It
 * <ul>
 *   <li>exposes the model only the tools its policy allows (the rest are invisible to it),</li>
 *   <li>re-checks the policy on every call, because a model can still ask for a tool it was not shown,</li>
 *   <li>caps the number of calls and the size of results,</li>
 *   <li>records every attempt, blocked or not, in a trace.</li>
 * </ul>
 * One ToolSet is created per agent run, so counters and the trace are per run.
 */
public final class ToolSet {

    private static final Logger LOG = Logger.getLogger(ToolSet.class);

    private final McpConnector connector;
    private final List<String> servers;
    private final ToolPolicy policy;
    private final int maxToolCalls;
    private final int maxResultBytes;
    private final List<ToolCallRecord> trace = new ArrayList<>();
    private final List<String> unavailable = new ArrayList<>();
    private final AtomicInteger executed = new AtomicInteger();

    public ToolSet(McpConnector connector, List<String> servers, ToolPolicy policy, int maxToolCalls, int maxResultBytes) {
        this.connector = connector;
        this.servers = List.copyOf(servers);
        this.policy = policy;
        this.maxToolCalls = maxToolCalls;
        this.maxResultBytes = maxResultBytes;
    }

    /** A server tool and whether this agent's policy lets it be called. */
    public record ToolStatus(String server, String tool, boolean allowed, String reason) {}

    /** Every tool the agent's servers advertise, each with its policy decision. For inspection and the demo. */
    public List<ToolStatus> inventory() {
        List<ToolStatus> out = new ArrayList<>();
        for (String server : servers) {
            for (ToolSpecification spec : connector.listTools(server)) {
                ToolPolicy.Decision d = policy.check(server, spec.name());
                out.add(new ToolStatus(server, spec.name(), d.allowed(), d.reason()));
            }
        }
        return out;
    }

    /** Separator in model-facing tool names; LLM APIs do not allow '.' in tool names. */
    public static final String SEP = "__";

    /**
     * Tools the model may see: advertised by the agent's servers and allowed by the policy. Names are "server__tool".
     * A server that cannot be reached is skipped and recorded in the trace as an error (see {@link #unavailableServers()}),
     * so the agent can still diagnose from the other sources. If no server at all is reachable, the failure is thrown.
     */
    public List<ToolSpecification> visibleTools() {
        List<ToolSpecification> out = new ArrayList<>();
        McpUnavailableException lastFailure = null;
        for (String server : servers) {
            List<ToolSpecification> specs;
            try {
                specs = connector.listTools(server);
            } catch (McpUnavailableException e) {
                LOG.warnf("MCP server '%s' unavailable at tool discovery, continuing without it: %s", server, e.getMessage());
                unavailable.add(server);
                trace.add(new ToolCallRecord("discovery-" + server, server, "(tool discovery)", null, "error", e.getMessage(), null, false));
                lastFailure = e;
                continue;
            }
            for (ToolSpecification spec : specs) {
                if (policy.isAllowed(server, spec.name())) {
                    out.add(spec.toBuilder().name(server + SEP + spec.name()).build());
                }
            }
        }
        if (lastFailure != null && unavailable.size() == servers.size()) {
            throw lastFailure;
        }
        return out;
    }

    /** Servers that could not be reached when the tools were listed. Their signals are missing for this run. */
    public List<String> unavailableServers() {
        return List.copyOf(unavailable);
    }

    /** Executes a model-facing call ("server__tool"). Always returns text for the model; see {@link #invoke}. */
    public String call(String callId, String modelFacingName, String argumentsJson) {
        int sep = modelFacingName.indexOf(SEP);
        String server = sep > 0 ? modelFacingName.substring(0, sep) : "";
        String tool = sep > 0 ? modelFacingName.substring(sep + SEP.length()) : modelFacingName;
        return invoke(callId, server, tool, argumentsJson);
    }

    /**
     * Executes a tool call if the policy and limits permit it. Returns the text for the model;
     * the outcome (executed, blocked or error) is recorded in the trace either way.
     */
    public String invoke(String callId, String server, String tool, String argumentsJson) {

        if (!servers.contains(server)) {
            return blocked(callId, server, tool, argumentsJson, "server '" + server + "' is not enabled for this agent");
        }
        ToolPolicy.Decision decision = policy.check(server, tool);
        if (!decision.allowed()) {
            return blocked(callId, server, tool, argumentsJson, decision.reason());
        }
        if (executed.get() >= maxToolCalls) {
            return blocked(callId, server, tool, argumentsJson, "max_tool_calls (" + maxToolCalls + ") reached");
        }
        executed.incrementAndGet();
        try {
            ToolResult r = connector.callTool(server, tool, argumentsJson);
            String text = r.text() == null ? "" : r.text();
            boolean truncated = text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > maxResultBytes;
            if (truncated) {
                text = new String(text.getBytes(java.nio.charset.StandardCharsets.UTF_8), 0, maxResultBytes,
                        java.nio.charset.StandardCharsets.UTF_8);
            }
            LOG.infof("TOOL EXECUTED %s.%s", server, tool);
            trace.add(new ToolCallRecord(callId, server, tool, argumentsJson, r.error() ? "error" : "executed",
                    r.error() ? "tool reported an error" : null, text, truncated));
            return r.error() ? "Tool error: " + text : text;
        } catch (McpUnavailableException e) {
            LOG.warnf("TOOL FAILED %s.%s: %s", server, tool, e.getMessage());
            trace.add(new ToolCallRecord(callId, server, tool, argumentsJson, "error", e.getMessage(), null, false));
            return "Tool error: " + e.getMessage();
        }
    }

    public List<ToolCallRecord> trace() {
        return List.copyOf(trace);
    }

    private String blocked(String callId, String server, String tool, String args, String reason) {
        LOG.warnf("TOOL BLOCKED %s.%s: %s", server, tool, reason);
        trace.add(new ToolCallRecord(callId, server, tool, args, "blocked", reason, null, false));
        return "Tool call blocked by policy: " + server + "." + tool + " is not permitted (" + reason
                + "). Do not retry it; continue without this tool.";
    }
}
