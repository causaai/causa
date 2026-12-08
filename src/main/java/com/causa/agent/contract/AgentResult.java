package com.causa.agent.contract;

import com.causa.agent.common.constants.AgentConstants;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;

/**
 * Message contract returned by an agent upon invocation.
 *
 * @param id               Unique run identifier
 * @param correlationId    Correlation identifier
 * @param agentName        Agent name that processed the request
 * @param operation        Operation executed
 * @param status           Execution status (e.g. SUCCEEDED, FAILED, TIMED_OUT)
 * @param output           Output payload produced by the agent
 * @param validationResult Validation verdict and detail (if validation is enabled)
 * @param externalRef      External resource reference (e.g. GitHub issue or PR URL)
 * @param error            Error message if status is FAILED or TIMED_OUT
 * @param startedAt        Timestamp when execution started
 * @param finishedAt       Timestamp when execution finished
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AgentResult(
        String id,
        String correlationId,
        String agentName,
        String operation,
        Status status,
        Map<String, Object> output,
        ValidationSummary validationResult,
        String externalRef,
        String error,
        Instant startedAt,
        Instant finishedAt
) {
    public AgentResult {
        output = output != null ? Collections.unmodifiableMap(new java.util.LinkedHashMap<>(output)) : Collections.emptyMap();
    }

    public enum Status {
        RUNNING,
        SUCCEEDED,
        FAILED,
        TIMED_OUT
    }

    public record ValidationSummary(
            String verdict,
            Double score,
            String ruleVerdict,
            String llmVerdict,
            Map<String, Object> details
    ) {
        public ValidationSummary {
            details = details != null ? Collections.unmodifiableMap(new java.util.LinkedHashMap<>(details)) : Collections.emptyMap();
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String id;
        private String correlationId;
        private String agentName;
        private String operation;
        private Status status;
        private Map<String, Object> output = Collections.emptyMap();
        private ValidationSummary validationResult;
        private String externalRef;
        private String error;
        private Instant startedAt;
        private Instant finishedAt;

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder correlationId(String correlationId) {
            this.correlationId = correlationId;
            return this;
        }

        public Builder agentName(String agentName) {
            this.agentName = agentName;
            return this;
        }

        public Builder operation(String operation) {
            this.operation = operation;
            return this;
        }

        public Builder status(Status status) {
            this.status = status;
            return this;
        }

        public Builder output(Map<String, Object> output) {
            this.output = output != null ? Collections.unmodifiableMap(new java.util.LinkedHashMap<>(output)) : Collections.emptyMap();
            return this;
        }

        public Builder validationResult(ValidationSummary validationResult) {
            this.validationResult = validationResult;
            return this;
        }

        public Builder externalRef(String externalRef) {
            this.externalRef = externalRef;
            return this;
        }

        public Builder error(String error) {
            this.error = error;
            return this;
        }

        public Builder startedAt(Instant startedAt) {
            this.startedAt = startedAt;
            return this;
        }

        public Builder finishedAt(Instant finishedAt) {
            this.finishedAt = finishedAt;
            return this;
        }

        public AgentResult build() {
            java.util.Objects.requireNonNull(status, AgentConstants.ERR_EXECUTION_STATUS_NULL);
            return new AgentResult(
                    id, correlationId, agentName, operation, status,
                    output, validationResult, externalRef, error,
                    startedAt, finishedAt
            );
        }
    }
}
