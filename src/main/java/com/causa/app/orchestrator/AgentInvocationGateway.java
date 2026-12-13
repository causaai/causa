package com.causa.app.orchestrator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jboss.logging.Logger;

/**
 * Guardrails around worker calls for one run: only agents named in the workflow (allowlist), at most
 * {@code maxInvokes} calls (retries count), and a timeout per call. One instance per run; not shared.
 * A timed-out call cannot be cancelled inside the worker: the gateway stops waiting and the worker may finish
 * in the background. A timeout is therefore never retried, so a slow worker is not started twice.
 */
public final class AgentInvocationGateway {

    private static final Logger LOG = Logger.getLogger(AgentInvocationGateway.class);

    private final WorkerInvoker invoker;
    private final ExecutorService executor;
    private final Set<String> allowlist;
    private final int maxInvokes;
    private final Duration timeout;
    private int invokes;

    public AgentInvocationGateway(WorkerInvoker invoker, ExecutorService executor, Set<String> allowlist,
                                  int maxInvokes, Duration timeout) {
        this.invoker = invoker;
        this.executor = executor;
        this.allowlist = Set.copyOf(allowlist);
        this.maxInvokes = maxInvokes;
        this.timeout = timeout;
    }

    public JsonNode invoke(String runId, String agentName, ObjectNode input) {
        if (!allowlist.contains(agentName)) {
            LOG.warnf("GATEWAY_REJECT runId=%s agent=%s reason=not-in-workflow allowed=%s", runId, agentName, allowlist);
            throw OrchestratorException.fatal("agent '" + agentName + "' is not allowed in this workflow (allowed: "
                    + allowlist + ")");
        }
        if (invokes >= maxInvokes) {
            LOG.warnf("GATEWAY_REJECT runId=%s agent=%s reason=max-invokes max=%d", runId, agentName, maxInvokes);
            throw OrchestratorException.fatal("max agent invokes per run reached (" + maxInvokes + ")");
        }
        invokes++;
        LOG.infof("GATEWAY_INVOKE runId=%s agent=%s invoke=%d/%d timeout=%s", runId, agentName, invokes, maxInvokes, timeout);

        CompletableFuture<JsonNode> call = CompletableFuture.supplyAsync(() -> invoker.invoke(agentName, input), executor);
        try {
            return call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            throw OrchestratorException.fatal("agent '" + agentName + "' timed out after " + timeout);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof OrchestratorException oe) {
                throw oe;
            }
            throw new OrchestratorException("agent '" + agentName + "' failed: " + cause, cause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw OrchestratorException.fatal("interrupted while waiting for agent '" + agentName + "'");
        }
    }

    public int invokes() {
        return invokes;
    }
}
