package com.causa.app.agent;

import com.causa.app.spec.DirectorySpecSource;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jboss.logging.Logger;

/**
 * Holds live agent instances. A reload builds every agent, then swaps the whole map atomically.
 * An agent that fails to build keeps its previous instance (if any) and reports the error.
 */
@ApplicationScoped
public class AgentRegistry {

    private static final Logger LOG = Logger.getLogger(AgentRegistry.class);

    /** Build outcome for one agent folder. */
    public record Status(String folder, String id, String version, boolean ready, String error) {}

    private record State(Map<String, AgentInstance> agents, Map<String, Status> statuses) {}

    @Inject
    AgentBuilder builder;

    private volatile State state = new State(Map.of(), Map.of());

    void onStart(@Observes StartupEvent ev) {
        reload();
    }

    public synchronized Map<String, Status> reload() {
        DirectorySpecSource source = DirectorySpecSource.classpath("agents");
        Map<String, AgentInstance> agents = new LinkedHashMap<>();
        Map<String, Status> statuses = new LinkedHashMap<>();
        for (Path dir : source.agentDirs()) {
            String folder = dir.getFileName().toString();
            try {
                DirectorySpecSource.Loaded loaded = source.load(dir);
                AgentInstance instance = builder.build(loaded);
                agents.put(instance.spec().id(), instance);
                statuses.put(folder, new Status(folder, instance.spec().id(), instance.spec().version(), true, null));
                LOG.infof("Agent '%s' v%s is READY", instance.spec().id(), instance.spec().version());
            } catch (RuntimeException e) {
                LOG.errorf("Agent folder '%s' failed to build: %s", folder, e.getMessage());
                AgentInstance previous = state.agents().get(folder);
                if (previous != null) {
                    agents.put(previous.spec().id(), previous);
                }
                statuses.put(folder, new Status(folder, null, null, previous != null, e.getMessage()));
            }
        }
        this.state = new State(Collections.unmodifiableMap(agents), Collections.unmodifiableMap(statuses));
        return state.statuses();
    }

    public Optional<AgentInstance> find(String id) {
        return Optional.ofNullable(state.agents().get(id));
    }

    public Map<String, AgentInstance> agents() {
        return state.agents();
    }

    public Map<String, Status> statuses() {
        return state.statuses();
    }
}
