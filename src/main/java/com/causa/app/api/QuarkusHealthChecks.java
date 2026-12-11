package com.causa.app.api;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import io.smallrye.health.api.Wellness;

/**
 * Exposes the LLM and agents checks from {@link HealthResource} on /q/health and /q/health/well. MCP servers are
 * optional, so they are left out here and reported only by /api/health.
 *
 * <p>These are {@code @Wellness}, not {@code @Readiness}/{@code @Liveness}, on purpose: the LLM check makes a real
 * call to an external provider, so wiring them into Kubernetes probes would pull pods out of the Service (or
 * restart them) whenever a third-party dependency hiccups. Wellness checks are reported but no probe uses them.
 */
@ApplicationScoped
public class QuarkusHealthChecks {

    @Inject
    HealthResource healthResource;

    @Produces
    @Wellness
    HealthCheck llm() {
        return () -> {
            HealthResource.LlmHealth llm = healthResource.checkLlmHealth();
            HealthCheckResponseBuilder b = HealthCheckResponse.named("llm").status("UP".equals(llm.status()))
                    .withData("status", llm.status());
            for (HealthResource.LlmProviderHealth p : llm.providers()) {
                b.withData(p.name(), p.error() == null ? p.status() : p.status() + ": " + p.error());
            }
            return b.build();
        };
    }

    @Produces
    @Wellness
    HealthCheck agents() {
        return () -> {
            HealthResource.AgentsHealth agents = healthResource.checkAgentsHealth();
            HealthCheckResponseBuilder b = HealthCheckResponse.named("agents").status("UP".equals(agents.status()))
                    .withData("status", agents.status());
            for (HealthResource.AgentItemHealth a : agents.catalog()) {
                b.withData(a.name(), a.error() == null ? a.status() : a.status() + ": " + a.error());
            }
            return b.build();
        };
    }
}
