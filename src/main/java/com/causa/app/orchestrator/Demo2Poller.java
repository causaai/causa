package com.causa.app.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * DEMO_2 trigger: on every tick, runs the DEMO_2 workflow, which asks the performance agent whether there are
 * config optimizations. Off unless {@code causa.orchestrator.performance-agent.enabled=true}. A tick is dropped while the
 * previous one is still running. With no {@code target-workloads} configured the performance agent decides
 * what to look at; otherwise DEMO_2 runs once per listed workload, one after another.
 */
@ApplicationScoped
public class Demo2Poller {

    private static final Logger LOG = Logger.getLogger(Demo2Poller.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    WorkflowOrchestrator orchestrator;

    @ConfigProperty(name = "causa.orchestrator.performance-agent.enabled", defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = "causa.orchestrator.performance-agent.poll-interval", defaultValue = "10m")
    String pollInterval;

    @ConfigProperty(name = "causa.orchestrator.performance-agent.target-workloads")
    Optional<List<String>> targetWorkloads;

    @ConfigProperty(name = "causa.orchestrator.performance-agent.repository-url")
    String repositoryUrl;

    @Scheduled(every = "{causa.orchestrator.performance-agent.poll-interval}",
            delayed = "{causa.orchestrator.performance-agent.initial-delay:1m}",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
            identity = "causa-orchestrator-performance-agent")
    void poll() {
        if (!enabled) {
            return;
        }
        List<String> workloads = targetWorkloads.orElse(List.of()).stream().map(String::strip).filter(w -> !w.isEmpty()).toList();
        LOG.infof("POLL_TICK interval=%s workloads=%s", pollInterval, workloads.isEmpty() ? "(performance agent decides)" : workloads);
        if (workloads.isEmpty()) {
            runOnce(null);
        } else {
            workloads.forEach(this::runOnce);
        }
    }

    private void runOnce(String workload) {
        try {
            ObjectNode input = JSON.createObjectNode();
            if (workload != null) {
                input.put(HandoffBag.TARGET_WORKLOAD, workload);
            }
            if (repositoryUrl != null && !repositoryUrl.isBlank()) {
                input.put(HandoffBag.REPOSITORY_URL, repositoryUrl.strip());
            }
            orchestrator.run("SCHEDULE", input);
        } catch (RuntimeException e) {
            // keep the schedule alive: a failed tick must not stop later ones
            LOG.errorf(e, "POLL_ERROR workload=%s reason=\"%s\"", workload, e.getMessage());
        }
    }
}
