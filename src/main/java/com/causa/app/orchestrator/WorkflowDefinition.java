package com.causa.app.orchestrator;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** A named, ordered list of steps, loaded from orchestrator/workflows/&lt;name&gt;.yaml. */
public record WorkflowDefinition(String name, List<WorkflowStep> steps) {

    public WorkflowDefinition {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }

    /** The worker agents this workflow may call: the gateway allowlist for a run. */
    public Set<String> agentNames() {
        Set<String> names = new LinkedHashSet<>();
        for (WorkflowStep step : steps) {
            if (step.isAgent()) {
                names.add(step.agent());
            }
        }
        return names;
    }
}
