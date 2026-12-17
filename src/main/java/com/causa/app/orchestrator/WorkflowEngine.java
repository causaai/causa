package com.causa.app.orchestrator;

import com.causa.app.orchestrator.WorkflowRunResult.StepResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Runs one workflow, step by step. For each step: check {@code requires}, run it (a worker through the
 * {@link AgentInvocationGateway} or a built-in action), merge its output into the {@link HandoffBag}, then
 * apply {@code continueWhen} and {@code onSuccess}. A failed step is retried up to
 * {@code max-retries-per-step} times and then aborts the run. Every transition is logged with the run id, so a
 * step that has a STEP_START and no STEP_END or STEP_FAIL is where a run is stuck.
 */
@ApplicationScoped
public class WorkflowEngine {

    /** Built-in actions a step may name instead of an agent. */
    public static final Set<String> ACTIONS = Set.of("create_github_issue");

    /** Same shape the scm agent's input schema requires for {@code issue_url}. */
    static final Pattern GITHUB_ISSUE_URL =
            Pattern.compile("^https://github\\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/issues/[0-9]+$");

    private static final Logger LOG = Logger.getLogger(WorkflowEngine.class);

    private enum StepOutcome { DONE, DUPLICATE }

    @Inject
    WorkerInvoker invoker;

    @Inject
    IssueCreator issueCreator;

    @Inject
    IssueBodyBuilder issueBodies;

    @Inject
    DedupeService dedupe;

    @ConfigProperty(name = "causa.orchestrator.max-agent-invokes-per-run", defaultValue = "5")
    int maxAgentInvokes;

    @ConfigProperty(name = "causa.orchestrator.max-retries-per-step", defaultValue = "1")
    int maxRetriesPerStep;

    @ConfigProperty(name = "causa.orchestrator.step-timeout", defaultValue = "600s")
    Duration stepTimeout;

    /** Value of the scm agent's {@code retry} input: 0 = reuse an existing PR/branch, 1 = always raise a new PR. */
    @ConfigProperty(name = "causa.orchestrator.scm-agent.retry", defaultValue = "0")
    int scmAgentRetry;

    /** The scm agent's input schema only accepts 0 or 1; anything else falls back to 0 so runs are not aborted. */
    @PostConstruct
    void normalizeScmAgentRetry() {
        if (scmAgentRetry != 0 && scmAgentRetry != 1) {
            LOG.warnf("SCM_RETRY_INVALID causa.orchestrator.scm-agent.retry=%d is not 0 or 1, using 0", scmAgentRetry);
            scmAgentRetry = 0;
        }
    }

    /** Worker calls run on their own threads so the gateway can stop waiting on a slow one. */
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public WorkflowRunResult execute(String runId, WorkflowDefinition workflow, HandoffBag bag) {
        AgentInvocationGateway gateway = new AgentInvocationGateway(
                invoker, executor, workflow.agentNames(), maxAgentInvokes, stepTimeout);
        List<StepResult> results = new ArrayList<>();
        int total = workflow.steps().size();

        for (int i = 0; i < total; i++) {
            WorkflowStep step = workflow.steps().get(i);
            String label = (i + 1) + "/" + total;
            String type = step.isAgent() ? "agent" : "action";
            LOG.infof("STEP_START runId=%s workflow=%s step=%s type=%s name=%s requires=%s",
                    runId, workflow.name(), label, type, step.name(), step.requires());
            long start = System.nanoTime();

            List<String> missing = bag.missing(step.requires());
            if (!missing.isEmpty()) {
                return fail(runId, workflow, bag, results, step, type, label, 0, start,
                        "missing required handoff key(s): " + missing + " (have " + bag.keys() + ")");
            }

            int attempts = 0;
            StepOutcome outcome = null;
            OrchestratorException failure = null;
            while (true) {
                attempts++;
                try {
                    outcome = runStep(runId, workflow, step, gateway, bag);
                    failure = null;
                    break;
                } catch (RuntimeException e) {
                    failure = e instanceof OrchestratorException oe ? oe : new OrchestratorException(e.toString(), e);
                    if (!failure.retryable() || attempts > maxRetriesPerStep) {
                        break;
                    }
                    LOG.warnf("STEP_RETRY runId=%s workflow=%s step=%s name=%s attempt=%d/%d cause=\"%s\"",
                            runId, workflow.name(), label, step.name(), attempts + 1, maxRetriesPerStep + 1,
                            failure.getMessage());
                }
            }
            if (failure != null) {
                return fail(runId, workflow, bag, results, step, type, label, attempts, start, failure.getMessage());
            }

            long ms = elapsedMs(start);
            if (outcome == StepOutcome.DUPLICATE) {
                results.add(new StepResult(step.name(), type, "skipped", attempts, ms, "finding already handled"));
                LOG.infof("DUPLICATE runId=%s workflow=%s step=%s name=%s action=skipped-run",
                        runId, workflow.name(), label, step.name());
                return finish(runId, workflow, RunStatus.SKIPPED_DUPLICATE, bag, results, null, null);
            }
            results.add(new StepResult(step.name(), type, "ok", attempts, ms, null));
            LOG.infof("STEP_END runId=%s workflow=%s step=%s name=%s outcome=ok attempts=%d durationMs=%d bagKeys=%s",
                    runId, workflow.name(), label, step.name(), attempts, ms, bag.keys());

            if (step.continueWhen() != null && !bag.isTrue(step.continueWhen())) {
                LOG.infof("STEP_SKIP runId=%s workflow=%s step=%s reason=NO_ACTION condition=%s is not true",
                        runId, workflow.name(), label, step.continueWhen());
                return finish(runId, workflow, RunStatus.NO_ACTION, bag, results, null, null);
            }
            if ("complete".equals(step.onSuccess())) {
                break;
            }
        }

        if (bag.has(HandoffBag.DIAGNOSIS_JSON) || bag.has(HandoffBag.PERFORMANCE_DIAGNOSIS_JSON)) {
            dedupe.markCompleted(DedupeService.findingFingerprint(bag));
        }
        return finish(runId, workflow, RunStatus.SUCCEEDED, bag, results, null, null);
    }

    private StepOutcome runStep(String runId, WorkflowDefinition workflow, WorkflowStep step,
                                AgentInvocationGateway gateway, HandoffBag bag) {
        if (step.isAgent()) {
            bag.merge(step.parameters());
            ObjectNode input = bag.snapshot();
            if (bag.has(HandoffBag.CHANGE_KIND)) {
                // workflows name the parameter changeKind; the scm agent's input field is change_kind
                input.put("change_kind", bag.text(HandoffBag.CHANGE_KIND));
            }
            if ("scm-agent".equals(step.agent())) {
                input.put("retry", scmAgentRetry);
            }
            JsonNode output = gateway.invoke(runId, step.agent(), input);
            if (output == null || !output.isObject()) {
                throw new OrchestratorException("agent '" + step.agent() + "' returned no JSON object output");
            }
            bag.merge(output);
            if ("diagnosis-agent".equals(step.agent()) && !bag.has(HandoffBag.DIAGNOSIS_JSON)) {
                bag.set(HandoffBag.DIAGNOSIS_JSON, output);
            } else if ("performance-agent".equals(step.agent()) && !bag.has(HandoffBag.PERFORMANCE_DIAGNOSIS_JSON)) {
                bag.set(HandoffBag.PERFORMANCE_DIAGNOSIS_JSON, output);
            }
            return StepOutcome.DONE;
        }
        return switch (step.action()) {
            case "create_github_issue" -> createGithubIssue(runId, workflow, bag);
            default -> throw OrchestratorException.fatal("unknown action '" + step.action() + "'");
        };
    }

    /** Raises the issue for the finding unless it was already handled; an existing issue is reused. */
    private StepOutcome createGithubIssue(String runId, WorkflowDefinition workflow, HandoffBag bag) {
        String fingerprint = DedupeService.findingFingerprint(bag);
        if (dedupe.isCompleted(fingerprint)) {
            dedupe.handledIssue(fingerprint).ifPresent(ref -> bag.put(HandoffBag.ISSUE_URL, ref));
            return StepOutcome.DUPLICATE;
        }
        var existing = dedupe.handledIssue(fingerprint);
        if (existing.isPresent()) {
            if (isGithubIssueUrl(existing.get())) {
                LOG.infof("ISSUE_REUSE runId=%s workflow=%s fingerprint=%s ref=%s (issue exists, only the PR step is retried)",
                        runId, workflow.name(), fingerprint, existing.get());
                bag.put(HandoffBag.ISSUE_URL, existing.get());
                return StepOutcome.DONE;
            }
            // e.g. a stub:// ref: never a real issue, so replaying it into scm would only fail its input schema.
            LOG.warnf("ISSUE_REF_INVALID runId=%s workflow=%s fingerprint=%s ref=%s (stored ref is not a GitHub issue URL, creating a new issue)",
                    runId, workflow.name(), fingerprint, existing.get());
        }
        IssueBodyBuilder.Issue issue = issueBodies.build(bag, fingerprint);
        String repositoryUrl = bag.has(HandoffBag.REPOSITORY_URL) ? bag.text(HandoffBag.REPOSITORY_URL) : null;
        String ref = issueCreator.create(issue.title(), issue.body(), fingerprint, repositoryUrl);
        if (ref == null || ref.isBlank()) {
            throw new OrchestratorException("issue creator returned no issue reference");
        }
        if (!isGithubIssueUrl(ref)) {
            throw new OrchestratorException("issue creator returned '" + ref
                    + "', which is not a GitHub issue URL (https://github.com/<owner>/<repo>/issues/<n>)");
        }
        dedupe.markHandled(fingerprint, ref);
        bag.put(HandoffBag.ISSUE_URL, ref);
        LOG.infof("ISSUE_CREATED runId=%s workflow=%s fingerprint=%s ref=%s", runId, workflow.name(), fingerprint, ref);
        return StepOutcome.DONE;
    }

    static boolean isGithubIssueUrl(String ref) {
        return ref != null && GITHUB_ISSUE_URL.matcher(ref).matches();
    }

    private WorkflowRunResult fail(String runId, WorkflowDefinition workflow, HandoffBag bag, List<StepResult> results,
                                   WorkflowStep step, String type, String label, int attempts, long start, String error) {
        long ms = elapsedMs(start);
        results.add(new StepResult(step.name(), type, "failed", attempts, ms, error));
        LOG.errorf("STEP_FAIL runId=%s workflow=%s step=%s name=%s attempts=%d durationMs=%d reason=\"%s\"",
                runId, workflow.name(), label, step.name(), attempts, ms, error);
        return finish(runId, workflow, RunStatus.FAILED, bag, results, step.name(), error);
    }

    private static WorkflowRunResult finish(String runId, WorkflowDefinition workflow, RunStatus status, HandoffBag bag,
                                            List<StepResult> results, String failedStep, String error) {
        return new WorkflowRunResult(runId, workflow.name(), status, bag.snapshot(), List.copyOf(results), failedStep, error);
    }

    private static long elapsedMs(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }
}
