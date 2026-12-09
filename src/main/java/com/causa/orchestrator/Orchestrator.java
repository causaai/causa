package com.causa.orchestrator;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.orchestrator.client.AgentClient;
import dev.langchain4j.agentic.AgenticServices;
import dev.langchain4j.agentic.UntypedAgent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The hub (architecture section 1), built on {@code langchain4j-agentic} workflows. No LLM: every step is plain
 * Java that calls an agent through {@link AgentClient}, so the flow is fixed and each step can be gated.
 * <p>
 * A flow is a {@code sequenceBuilder()} of steps that share an {@code AgenticScope}. Today each flow has one step,
 * the call to the trigger agent. Later steps (validation gate, SCM {@code propose}, SCM {@code open-pr}) are
 * further {@link #step} entries in the same sequence. Each step reads its input from the scope and writes its
 * {@link AgentResult} back to it.
 * <p>
 * The last step's {@link AgentResult} is the report: the answer is in {@code output} and the agent's
 * self-validation is in {@code validationResult}.
 */
@ApplicationScoped
public class Orchestrator {

    /** Scope key holding the {@link AgentResult} returned by the flow. */
    static final String RESULT_KEY = "result";

    /** Scope key for the id tying the steps of one run together. */
    static final String CORRELATION_KEY = "correlationId";

    private final AgentClient agents;
    private final Map<String, UntypedAgent> flows = new ConcurrentHashMap<>();

    @Inject
    public Orchestrator(AgentClient agents) {
        this.agents = Objects.requireNonNull(agents, "agents");
    }

    /**
     * Runs the flow that starts with the named agent, and returns that agent's result.
     *
     * @param agentName     agent to start with, e.g. {@code diagnosis} or {@code perf}
     * @param input         input for the agent
     * @param correlationId ties the steps of one flow together, generated when null
     */
    public AgentResult run(String agentName, Map<String, Object> input, String correlationId) {
        Map<String, Object> scopeInput = new HashMap<>(input != null ? input : Map.of());
        scopeInput.put(CORRELATION_KEY, correlationId != null ? correlationId : UUID.randomUUID().toString());
        return (AgentResult) flows.computeIfAbsent(agentName, this::flow).invoke(scopeInput);
    }

    private UntypedAgent flow(String agentName) {
        return AgenticServices.sequenceBuilder()
                .name(agentName + "-flow")
                .subAgents(step(agentName, "run"))
                .outputKey(RESULT_KEY)
                .build();
    }

    /** One step: call {@code agentName} with the scope's input and store its result under {@link #RESULT_KEY}. */
    private Object step(String agentName, String operation) {
        return AgenticServices.agentAction(scope -> {
            Map<String, Object> input = new HashMap<>(scope.state());
            String correlationId = String.valueOf(input.remove(CORRELATION_KEY));
            AgentRequest request = new AgentRequest(UUID.randomUUID().toString(), correlationId, agentName,
                    operation, input, null);
            scope.writeState(RESULT_KEY, agents.invoke(agentName, request));
        });
    }
}
