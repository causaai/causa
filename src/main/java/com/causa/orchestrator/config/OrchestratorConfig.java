package com.causa.orchestrator.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.util.Map;

/**
 * Deployment-side configuration for the orchestrator (hub). Agent URLs live here, never in agent.yaml
 * (architecture section 3).
 */
@ConfigMapping(prefix = "causa.orchestrator")
public interface OrchestratorConfig {

    /** Endpoints answer only when this container runs the orchestrator. */
    @WithDefault("false")
    boolean enabled();

    /** Agent services keyed by agent name, e.g. {@code diagnosis}, {@code scm}, {@code perf}. */
    Map<String, AgentEndpoint> agents();

    interface AgentEndpoint {
        /** Base URL of the agent Service. */
        String url();

        /** Must exceed the agent's own {@code limits.timeoutSec}. */
        @WithDefault("330")
        int timeoutSec();
    }
}
