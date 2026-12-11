package com.causa.app.orchestrator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * How the orchestrator runs a worker agent: JSON in, JSON out. Failure is an {@link OrchestratorException}.
 * A seam so the orchestrator never depends on the agent framework classes directly.
 */
public interface WorkerInvoker {

    JsonNode invoke(String agentName, ObjectNode input);
}
