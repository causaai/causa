package com.causa.app.orchestrator;

import java.util.List;
import java.util.Map;

/**
 * One step of a workflow: either a call to a worker {@code agent} or a built-in orchestrator {@code action}
 * (exactly one of the two is set).
 *
 * @param agent        worker agent id in the AgentRegistry
 * @param action       built-in action, see {@link WorkflowEngine#ACTIONS}
 * @param operation    informational only: the registry's agents have a single run entry point
 * @param requires     handoff keys that must be present before the step runs
 * @param parameters   for an agent step, merged into the worker input (and the handoff); for an action, its options
 * @param continueWhen handoff key that must be true after the step, otherwise the run ends as NO_ACTION
 * @param onSuccess    {@code next} (default) or {@code complete}
 * @param onFailure    {@code abort} (default, the only supported value)
 */
public record WorkflowStep(
        String agent,
        String action,
        String operation,
        List<String> requires,
        Map<String, String> parameters,
        String continueWhen,
        String onSuccess,
        String onFailure) {

    public WorkflowStep {
        requires = requires == null ? List.of() : List.copyOf(requires);
        parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
        onSuccess = onSuccess == null ? "next" : onSuccess;
        onFailure = onFailure == null ? "abort" : onFailure;
    }

    public boolean isAgent() {
        return agent != null;
    }

    /** The agent id or action name, for logs. */
    public String name() {
        return agent != null ? agent : action;
    }
}
