package com.causa.app.orchestrator;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.Locale;

/** Maps a trigger to the workflow it starts: ALERT or DEMO_1 gives DEMO_1; SCHEDULE or DEMO_2 gives DEMO_2. */
@ApplicationScoped
public class TriggerMapper {

    public String map(String trigger) {
        if (trigger == null) {
            throw OrchestratorException.fatal("trigger is required");
        }
        return switch (trigger.strip().toUpperCase(Locale.ROOT)) {
            case "ALERT", "DEMO_1" -> "DEMO_1";
            case "SCHEDULE", "DEMO_2" -> "DEMO_2";
            default -> throw OrchestratorException.fatal("Unknown trigger '" + trigger
                    + "' (expected ALERT, SCHEDULE, DEMO_1 or DEMO_2)");
        };
    }
}
