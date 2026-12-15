package com.causa.app.orchestrator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

/** Test doubles shared by the orchestrator tests: fake workers, a fake GitHub issue creator, an engine builder. */
final class Fakes {

    static final ObjectMapper M = new ObjectMapper();

    private Fakes() {}

    /** Parses a JSON object literal. */
    static ObjectNode obj(String json) {
        try {
            return (ObjectNode) M.readTree(json);
        } catch (java.io.IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One recorded worker call. */
    record Call(String agent, ObjectNode input) {}

    /**
     * Worker agents that return the output the real ones are expected to: diagnosis gives diagnosis_json,
     * performance gives optimizations_found and performance_diagnosis_json, scm gives pr_url.
     * A handler registered with {@link #on} replaces the default for one agent.
     */
    static final class FakeWorkers implements WorkerInvoker {
        private final List<Call> calls = Collections.synchronizedList(new ArrayList<>());
        private final Map<String, Function<ObjectNode, JsonNode>> handlers = new ConcurrentHashMap<>();

        FakeWorkers on(String agent, Function<ObjectNode, JsonNode> handler) {
            handlers.put(agent, handler);
            return this;
        }

        @Override
        public JsonNode invoke(String agent, ObjectNode input) {
            calls.add(new Call(agent, input));
            Function<ObjectNode, JsonNode> handler = handlers.get(agent);
            return handler != null ? handler.apply(input) : defaultOutput(agent);
        }

        static JsonNode defaultOutput(String agent) {
            return switch (agent) {
                case "diagnosis-agent" -> obj("{\"diagnosis_json\":{\"cause\":\"heap exhaustion\"}}");
                case "performance-agent" -> obj("{\"optimizations_found\":true,"
                        + "\"performance_diagnosis_json\":{\"recommendation\":\"raise memory limit to 2Gi\"}}");
                case "scm-agent" -> obj("{\"pr_url\":\"https://github.com/acme/app/pull/7\"}");
                default -> throw new IllegalStateException("no default output for " + agent);
            };
        }

        /** Agent names in call order. */
        List<String> agents() {
            synchronized (calls) {
                return calls.stream().map(Call::agent).toList();
            }
        }

        int count(String agent) {
            return (int) agents().stream().filter(agent::equals).count();
        }

        /** The input of the most recent call to the agent. */
        ObjectNode lastInput(String agent) {
            synchronized (calls) {
                for (int i = calls.size() - 1; i >= 0; i--) {
                    if (calls.get(i).agent().equals(agent)) {
                        return calls.get(i).input();
                    }
                }
            }
            throw new AssertionError("agent '" + agent + "' was never called; calls were " + agents());
        }
    }

    /** A GitHub issue creator that records what it was asked to create. */
    static final class FakeIssues implements IssueCreator {
        final AtomicInteger count = new AtomicInteger();
        volatile String lastTitle;
        volatile String lastBody;
        volatile String lastFingerprint;
        /** When set, decides the result (or throws); null means "return a new issue URL". */
        volatile Supplier<String> override;

        @Override
        public String create(String title, String body, String fingerprint) {
            int n = count.incrementAndGet();
            lastTitle = title;
            lastBody = body;
            lastFingerprint = fingerprint;
            return override != null ? override.get() : "https://github.com/acme/app/issues/" + n;
        }
    }

    /** A WorkflowEngine wired by hand, without Quarkus. */
    static WorkflowEngine engine(WorkerInvoker workers, IssueCreator issues, DedupeService dedupe,
                                 int maxInvokes, int maxRetries, Duration timeout) {
        WorkflowEngine engine = new WorkflowEngine();
        engine.invoker = workers;
        engine.issueCreator = issues;
        engine.issueBodies = new IssueBodyBuilder();
        engine.dedupe = dedupe;
        engine.maxAgentInvokes = maxInvokes;
        engine.maxRetriesPerStep = maxRetries;
        engine.stepTimeout = timeout;
        return engine;
    }

    /** Defaults used by most tests: 5 invokes per run, 1 retry per step, 5 second timeout. */
    static WorkflowEngine engine(WorkerInvoker workers, IssueCreator issues, DedupeService dedupe) {
        return engine(workers, issues, dedupe, 5, 1, Duration.ofSeconds(5));
    }
}
