package com.causa.app.mcp;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One entry of the tool-call trace returned with every agent run. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ToolCallRecord(
        String id,
        String server,
        String tool,
        String arguments,
        /** "executed", "blocked", or "error" (the MCP call itself failed). */
        String outcome,
        /** For blocked calls: the policy reason. */
        String reason,
        /** For executed calls: the tool result text (truncated to the result size cap). */
        String result,
        boolean truncated) {}
