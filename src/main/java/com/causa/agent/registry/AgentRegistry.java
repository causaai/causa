package com.causa.agent.registry;

import com.causa.agent.common.constants.AgentConstants;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory registry holding loaded {@link Agent} definitions keyed by agent name.
 */
@ApplicationScoped
public class AgentRegistry {

    private final Map<String, Agent> agents = new ConcurrentHashMap<>();

    /**
     * Registers an agent definition. If an agent with the same name already exists, it is overwritten.
     *
     * @param agent The agent definition to register
     */
    public void register(Agent agent) {
        Objects.requireNonNull(agent, AgentConstants.ERR_AGENT_DEFINITION_NULL);
        String name = agent.name();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(AgentConstants.ERR_AGENT_NAME_BLANK);
        }
        agents.put(name, agent);
    }

    /**
     * Retrieves an agent definition by name.
     *
     * @param name The agent name
     * @return Optional containing the Agent if found, or empty Optional otherwise
     */
    public Optional<Agent> get(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(agents.get(name));
    }

    /**
     * Checks if an agent with the given name is registered.
     *
     * @param name The agent name
     * @return {@code true} if present, {@code false} otherwise
     */
    public boolean has(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        return agents.containsKey(name);
    }

    /**
     * Returns an unmodifiable snapshot list of all registered agents.
     *
     * @return List of registered agents
     */
    public List<Agent> list() {
        return Collections.unmodifiableList(new ArrayList<>(agents.values()));
    }

    /**
     * Returns the total count of registered agents.
     *
     * @return Agent count
     */
    public int size() {
        return agents.size();
    }

    /**
     * Clears all registered agents.
     */
    public void clear() {
        agents.clear();
    }
}
