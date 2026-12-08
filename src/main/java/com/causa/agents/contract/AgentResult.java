package com.causa.agents.contract;

import java.util.Map;

/**
 * Standard result envelope returned by an agent after execution.
 *
 * @param runId           unique execution identifier matching the request
 * @param agentName       name of the agent that produced this result
 * @param status          execution outcome status
 * @param outputPayload   output data produced by the agent
 * @param errorMessage    error details if status is FAILED or TIMED_OUT
 * @param executionTimeMs total execution duration in milliseconds
 */
public record AgentResult(
    String runId,
    String agentName,
    AgentStatus status,
    Map<String, Object> outputPayload,
    // TODO: Add validation output in the future when agent validation engine is implemented
    String errorMessage,
    long executionTimeMs
) {
    /**
     * Creates a successful agent result.
     *
     * @param runId     execution identifier
     * @param agentName executing agent name
     * @param payload   generated output payload
     * @param timeMs    execution duration in milliseconds
     * @return successful {@link AgentResult}
     */
    public static AgentResult success(String runId, String agentName, Map<String, Object> payload, long timeMs) {
        return new AgentResult(runId, agentName, AgentStatus.SUCCESS, payload, null, timeMs);
    }

    /**
     * Creates a failed agent result.
     *
     * @param runId     execution identifier
     * @param agentName executing agent name
     * @param error     error message describing the failure
     * @param timeMs    execution duration in milliseconds
     * @return failed {@link AgentResult}
     */
    public static AgentResult failure(String runId, String agentName, String error, long timeMs) {
        return new AgentResult(runId, agentName, AgentStatus.FAILED, null, error, timeMs);
    }
}
