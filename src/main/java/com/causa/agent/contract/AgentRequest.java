package com.causa.agent.contract;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Collections;
import java.util.Map;

/**
 * Message contract sent from the orchestrator or API client to invoke an agent.
 *
 * @param id            Unique run identifier
 * @param correlationId Correlation identifier for tracing across multi-agent workflows
 * @param agentName     Target agent name (e.g. diagnosis, scm, perf)
 * @param operation     Operation to execute (default: "run", or "propose", "open-pr")
 * @param input         Input payload for the agent
 * @param parameters    Optional runtime parameters or overrides
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AgentRequest(
        String id,
        String correlationId,
        String agentName,
        String operation,
        Map<String, Object> input,
        Map<String, Object> parameters
) {
    public AgentRequest {
        if (operation == null || operation.isBlank()) {
            operation = "run";
        }
        input = input != null ? Collections.unmodifiableMap(new java.util.LinkedHashMap<>(input)) : Collections.emptyMap();
        parameters = parameters != null ? Collections.unmodifiableMap(new java.util.LinkedHashMap<>(parameters)) : Collections.emptyMap();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String id;
        private String correlationId;
        private String agentName;
        private String operation = "run";
        private Map<String, Object> input = Collections.emptyMap();
        private Map<String, Object> parameters = Collections.emptyMap();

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

        public Builder input(Map<String, Object> input) {
            this.input = input != null ? Collections.unmodifiableMap(new java.util.LinkedHashMap<>(input)) : Collections.emptyMap();
            return this;
        }

        public Builder parameters(Map<String, Object> parameters) {
            this.parameters = parameters != null ? Collections.unmodifiableMap(new java.util.LinkedHashMap<>(parameters)) : Collections.emptyMap();
            return this;
        }

        public AgentRequest build() {
            return new AgentRequest(id, correlationId, agentName, operation, input, parameters);
        }
    }
}
