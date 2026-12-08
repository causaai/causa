package com.causa.agents.contract;

/**
 * Status of an agent execution lifecycle.
 */
public enum AgentStatus {
    /**
     * Agent execution completed successfully without unhandled errors.
     */
    SUCCESS,

    /**
     * Agent encountered an unhandled exception or critical runtime failure.
     */
    FAILED,

    /**
     * Agent self-validation failed to meet required thresholds.
     */
    VALIDATION_FAILED,

    /**
     * Agent execution exceeded its configured timeoutSec limit.
     */
    TIMED_OUT
}
