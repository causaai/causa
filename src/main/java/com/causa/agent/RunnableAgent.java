package com.causa.agent;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.agent.registry.Agent;
import com.causa.agent.common.constants.AgentConstants;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Concrete runnable agent assembled from an {@link Agent} definition by the {@code AgentFactory}.
 * <p>
 * Lifecycle for one request:
 * <ol>
 *   <li>Execute pre-LLM workflows if defined in {@code agent.yaml}.</li>
 *   <li>Execute LLM tool loop with allowed tools and skills if {@code llm} is configured.</li>
 *   <li>Execute rule-based and LLM-based output validation if {@code validation} is configured.</li>
 *   <li>Construct and return the {@link AgentResult}.</li>
 * </ol>
 */
public class RunnableAgent {

    private final Agent definition;

    public RunnableAgent(Agent definition) {
        this.definition = Objects.requireNonNull(definition, AgentConstants.ERR_AGENT_DEFINITION_NULL);
    }

    public Agent getDefinition() {
        return definition;
    }

    public String getName() {
        return definition.name();
    }

    /**
     * Executes the agent lifecycle for the given request.
     *
     * @param request Input request containing payload, correlation ID, and operation
     * @return Execution result with output payload and validation verdict
     */
    public AgentResult run(AgentRequest request) {
        Instant startedAt = Instant.now();
        String runId = request.id() != null ? request.id() : "";
        String correlationId = request.correlationId() != null ? request.correlationId() : "";
        String operation = request.operation() != null ? request.operation() : "run";

        try {
            Map<String, Object> context = new HashMap<>(request.input());

            // 1. Run workflows if defined
            executeWorkflows(context, request);

            // 2. Run LLM tool loop if LLM is configured
            if (definition.spec().hasLlm()) {
                executeToolLoop(context, request);
            }

            // 3. Run validation if configured
            AgentResult.ValidationSummary validationSummary = null;
            if (definition.spec().hasValidation()) {
                validationSummary = validateOutput(context);
            }

            Instant finishedAt = Instant.now();

            return AgentResult.builder()
                    .id(runId)
                    .correlationId(correlationId)
                    .agentName(getName())
                    .operation(operation)
                    .status(AgentResult.Status.SUCCEEDED)
                    .output(Collections.unmodifiableMap(new java.util.LinkedHashMap<>(context)))
                    .validationResult(validationSummary)
                    .startedAt(startedAt)
                    .finishedAt(finishedAt)
                    .build();

        } catch (Exception e) {
            Instant finishedAt = Instant.now();
            return AgentResult.builder()
                    .id(runId)
                    .correlationId(correlationId)
                    .agentName(getName())
                    .operation(operation)
                    .status(AgentResult.Status.FAILED)
                    .error(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName())
                    .startedAt(startedAt)
                    .finishedAt(finishedAt)
                    .build();
        }
    }

    protected void executeWorkflows(Map<String, Object> context, AgentRequest request) {
        // Workflow hook point for sub-classes or workflow beans
    }

    protected void executeToolLoop(Map<String, Object> context, AgentRequest request) {
        // Tool loop execution hook point
    }

    protected AgentResult.ValidationSummary validateOutput(Map<String, Object> context) {
        // Output validation hook point
        return new AgentResult.ValidationSummary("VERIFIED", 1.0, "PASSED", "PASSED", Collections.emptyMap());
    }
}
