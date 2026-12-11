package com.causa.app.orchestrator;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Entry point for one orchestrator run in CAP (Causa Agentic Platform). It has no LLM and calls no MCP server:
 * it maps the trigger to a workflow, takes the duplicate-run lock, seeds the handoff from the caller's input,
 * runs the {@link WorkflowEngine} and returns the final handoff as the output. Workers are only reached through
 * the engine's gateway.
 */
@ApplicationScoped
public class WorkflowOrchestrator {

    private static final Logger LOG = Logger.getLogger(WorkflowOrchestrator.class);

    @Inject
    TriggerMapper triggers;

    @Inject
    WorkflowDefinitionLoader loader;

    @Inject
    WorkflowEngine engine;

    @Inject
    DedupeService dedupe;

    /**
     * @param trigger ALERT, SCHEDULE, DEMO_1 or DEMO_2
     * @param input   becomes the initial handoff (target_workload, alert_fingerprint, correlationId, ...)
     * @throws OrchestratorException for an unknown trigger
     */
    public WorkflowRunResult run(String trigger, JsonNode input) {
        String workflowName = triggers.map(trigger);
        String runId = UUID.randomUUID().toString().substring(0, 8);
        HandoffBag bag = HandoffBag.seed(input);
        if (!bag.has(HandoffBag.CORRELATION_ID)) {
            bag.put(HandoffBag.CORRELATION_ID, UUID.randomUUID().toString());
        }
        String alertFingerprint = bag.text(HandoffBag.ALERT_FINGERPRINT);

        long start = System.nanoTime();
        LOG.infof("RUN_START runId=%s workflow=%s trigger=%s correlationId=%s target=%s inputKeys=%s",
                runId, workflowName, trigger, bag.text(HandoffBag.CORRELATION_ID),
                bag.text(HandoffBag.TARGET_WORKLOAD), bag.keys());

        if (!dedupe.tryStart(alertFingerprint)) {
            LOG.infof("DUPLICATE runId=%s workflow=%s alertFingerprint=%s action=skipped-run (already running)",
                    runId, workflowName, alertFingerprint);
            WorkflowRunResult skipped = new WorkflowRunResult(runId, workflowName, RunStatus.SKIPPED_DUPLICATE,
                    bag.snapshot(), java.util.List.of(), null, null);
            logEnd(skipped, start);
            return skipped;
        }
        try {
            WorkflowDefinition workflow = loader.load(workflowName);
            WorkflowRunResult result = engine.execute(runId, workflow, bag);
            logEnd(result, start);
            return result;
        } finally {
            dedupe.finish(alertFingerprint);
        }
    }

    private static void logEnd(WorkflowRunResult r, long startNanos) {
        long ms = (System.nanoTime() - startNanos) / 1_000_000;
        LOG.infof("RUN_END runId=%s workflow=%s status=%s failedStep=%s durationMs=%d",
                r.runId(), r.workflow(), r.status(), r.failedStep(), ms);
    }
}
