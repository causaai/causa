package com.causa.app.orchestrator;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * Outcome of one run: status, the final handoff (the output), and what each step did.
 * {@code failedStep} and {@code error} are set only for FAILED.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorkflowRunResult(
        String runId,
        String workflow,
        RunStatus status,
        JsonNode output,
        List<StepResult> steps,
        String failedStep,
        String error) {

    /** What one step did. {@code outcome} is ok, failed or skipped. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StepResult(String name, String type, String outcome, int attempts, long durationMs, String error) {}
}
