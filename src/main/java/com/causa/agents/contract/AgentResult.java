package com.causa.agents.contract;

import java.util.Map;

public record AgentResult(
    String runId,
    String agentName,
    AgentStatus status,
    Map<String, Object> outputPayload,
    AgentVerdict verdict,
    String errorMessage,
    long executionTimeMs
) {
    public static AgentResult success(String runId, String agentName, Map<String, Object> payload, AgentVerdict verdict, long timeMs) {
        return new AgentResult(runId, agentName, AgentStatus.SUCCESS, payload, verdict, null, timeMs);
    }

    public static AgentResult failure(String runId, String agentName, String error, long timeMs) {
        return new AgentResult(runId, agentName, AgentStatus.FAILED, null, null, error, timeMs);
    }
}
