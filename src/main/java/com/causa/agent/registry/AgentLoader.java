package com.causa.agent.registry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Parses an {@code agent.yaml} into an {@link Agent}. Definition only, nothing runs.
 */
public final class AgentLoader {

    public static final String DEFINITION_FILE = "agent.yaml";

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private AgentLoader() {
    }

    /**
     * Loads {@code <definitionsDir>/<agentName>/agent.yaml}.
     *
     * @throws IllegalArgumentException if the name is not a plain folder name or the file does not exist
     */
    public static Agent load(Path definitionsDir, String agentName) {
        Path file = agentDir(definitionsDir, agentName).resolve(DEFINITION_FILE);
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("agent.yaml not found for agent '" + agentName + "'");
        }
        try {
            Agent agent = YAML.readValue(file.toFile(), Agent.class);
            if (!agentName.equals(agent.name())) {
                throw new IllegalArgumentException("metadata.name '" + agent.name()
                        + "' does not match agent folder '" + agentName + "'");
            }
            return agent;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot parse agent.yaml for agent '" + agentName + "'", e);
        }
    }

    /** Folder of one agent. Rejects names that would escape {@code definitionsDir}. */
    public static Path agentDir(Path definitionsDir, String agentName) {
        if (agentName == null || agentName.isBlank()) {
            throw new IllegalArgumentException("Agent name must not be blank");
        }
        Path base = definitionsDir.toAbsolutePath().normalize();
        Path dir = base.resolve(agentName).normalize();
        if (!dir.startsWith(base) || dir.equals(base)) {
            throw new IllegalArgumentException("Invalid agent name: '" + agentName + "'");
        }
        return dir;
    }
}
