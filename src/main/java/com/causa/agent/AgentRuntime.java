package com.causa.agent;

import com.causa.agent.config.AgentRuntimeConfig;
import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.agent.registry.Agent;
import com.causa.agent.registry.AgentLoader;
import com.causa.agent.validation.ValidationEngine;
import dev.langchain4j.agentic.UntypedAgent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Initialization step (architecture section 4): at container start, reads {@code AGENT_NAME}, loads that
 * agent.yaml and builds the agent once. A wrong or missing definition fails startup instead of falling back.
 * <p>
 * {@link #run} applies {@code limits.timeoutSec} and maps every outcome, including exceptions, to an
 * {@link AgentResult}. It never throws.
 */
@ApplicationScoped
public class AgentRuntime {

    private static final Logger LOG = Logger.getLogger(AgentRuntime.class);

    private final AgentRuntimeConfig config;
    private final AgentFactory factory;

    private volatile Agent definition;
    private volatile UntypedAgent agent;
    private volatile String taskTemplate;
    private volatile ValidationEngine validation;

    @Inject
    public AgentRuntime(AgentRuntimeConfig config, AgentFactory factory) {
        this.config = config;
        this.factory = factory;
    }

    void onStart(@Observes StartupEvent event) {
        Optional<String> name = config.name().filter(n -> !n.isBlank());
        if (name.isEmpty()) {
            LOG.info("causa.agent.name is not set, no agent is started");
            return;
        }
        Path definitionsDir = Path.of(config.definitionsDir());
        Agent loaded = AgentLoader.load(definitionsDir, name.get());
        Path agentDir = AgentLoader.agentDir(definitionsDir, name.get());
        taskTemplate = factory.taskTemplate(loaded, agentDir);
        validation = loaded.spec().hasValidation() ? new ValidationEngine(loaded.spec().validation()) : null;
        agent = factory.create(loaded, agentDir);
        definition = loaded;
        LOG.infof("Agent '%s' initialized", loaded.name());
    }

    /** @return the agent name, or empty if this container is not an agent */
    public Optional<String> agentName() {
        return Optional.ofNullable(definition).map(Agent::name);
    }

    public AgentResult run(AgentRequest request) {
        Instant startedAt = Instant.now();
        AgentResult.Builder result = AgentResult.builder()
                .id(request.id())
                .correlationId(request.correlationId())
                .agentName(definition.name())
                .operation(request.operation())
                .startedAt(startedAt);

        if (!definition.spec().operations().contains(request.operation())) {
            return result.status(AgentResult.Status.FAILED)
                    .error("Unsupported operation")
                    .finishedAt(Instant.now())
                    .build();
        }

        Map<String, Object> input = new HashMap<>(request.input());
        input.put("operation", request.operation());
        String task = PromptTemplate.render(taskTemplate, input);

        CompletableFuture<Object> future = CompletableFuture.supplyAsync(() -> agent.invoke(Map.of(AgentFactory.TASK_KEY, task)));
        try {
            Object answer = future.get(definition.spec().limits().timeoutSec(), TimeUnit.SECONDS);
            Map<String, Object> output = new LinkedHashMap<>();
            output.put(AgentFactory.OUTPUT_KEY, answer);
            if (validation != null) {
                result.validationResult(validation.validate(String.valueOf(answer)));
            }
            return result.status(AgentResult.Status.SUCCEEDED).output(output).finishedAt(Instant.now()).build();
        } catch (TimeoutException e) {
            future.cancel(true);
            return result.status(AgentResult.Status.TIMED_OUT)
                    .error("Agent exceeded timeout")
                    .finishedAt(Instant.now())
                    .build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return result.status(AgentResult.Status.FAILED).error("Interrupted").finishedAt(Instant.now()).build();
        } catch (ExecutionException e) {
            LOG.errorf(e.getCause(), "Agent '%s' failed", definition.name());
            return result.status(AgentResult.Status.FAILED).error("Agent execution failed").finishedAt(Instant.now()).build();
        }
    }
}
