package com.causa.agent.registry;

import com.causa.agent.common.constants.AgentConstants;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Discovers and parses declarative agent profile YAML definitions ({@code profile.yaml} or {@code agent.yaml}).
 */
@ApplicationScoped
public class AgentLoader {

    private static final Logger LOG = Logger.getLogger(AgentLoader.class);

    private final ObjectMapper yamlMapper;

    public AgentLoader() {
        this.yamlMapper = new ObjectMapper(new YAMLFactory());
    }

    /**
     * Parses an agent definition from YAML text content.
     *
     * @param yamlContent Raw YAML string
     * @return Parsed {@link Agent}
     * @throws IOException If parsing fails
     */
    public Agent loadFromYaml(String yamlContent) throws IOException {
        Objects.requireNonNull(yamlContent, AgentConstants.ERR_YAML_CONTENT_NULL);
        return yamlMapper.readValue(yamlContent, Agent.class);
    }

    /**
     * Parses an agent definition from an {@link InputStream}.
     *
     * @param inputStream YAML input stream
     * @return Parsed {@link Agent}
     * @throws IOException If reading or parsing fails
     */
    public Agent loadFromInputStream(InputStream inputStream) throws IOException {
        Objects.requireNonNull(inputStream, AgentConstants.ERR_INPUT_STREAM_NULL);
        return yamlMapper.readValue(inputStream, Agent.class);
    }

    /**
     * Parses an agent definition from a file path (e.g. {@code profile.yaml}).
     *
     * @param filePath Path to the YAML profile file
     * @return Parsed {@link Agent}
     * @throws IOException If file reading or parsing fails
     */
    public Agent loadFromPath(Path filePath) throws IOException {
        Objects.requireNonNull(filePath, AgentConstants.ERR_FILE_PATH_NULL);
        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            throw new IllegalArgumentException("Profile path does not exist or is not a file: " + filePath);
        }
        return yamlMapper.readValue(filePath.toFile(), Agent.class);
    }

    /**
     * Discovers and loads all agent profiles within a given root directory.
     * Scans for files named {@code profile.yaml}, {@code profile.yml}, {@code agent.yaml}, or {@code agent.yml}.
     *
     * @param directory Root directory containing agent profile sub-folders
     * @return List of parsed agents
     */
    public List<Agent> discoverAndLoad(Path directory) {
        if (directory == null || !Files.exists(directory) || !Files.isDirectory(directory)) {
            return List.of();
        }

        List<Agent> loadedAgents = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(directory, 3)) {
            List<Path> profileFiles = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> {
                        String fileName = path.getFileName().toString();
                        return fileName.equalsIgnoreCase("profile.yaml") ||
                                fileName.equalsIgnoreCase("profile.yml") ||
                                fileName.equalsIgnoreCase("agent.yaml") ||
                                fileName.equalsIgnoreCase("agent.yml");
                    })
                    .toList();

            for (Path profileFile : profileFiles) {
                try {
                    Agent agent = loadFromPath(profileFile);
                    if (agent.name() != null && !agent.name().isBlank()) {
                        loadedAgents.add(agent);
                        LOG.infof("Loaded agent profile '%s' from %s", agent.name(), profileFile);
                    }
                } catch (Exception e) {
                    LOG.errorf(e, "Failed to load agent profile from %s: %s", profileFile, e.getMessage());
                }
            }
        } catch (IOException e) {
            LOG.errorf(e, "Error scanning directory %s for agent profiles: %s", directory, e.getMessage());
        }

        return loadedAgents;
    }

    /**
     * Discovers agent profiles from the environment-configured {@code $AGENTS_DIR} and registers them into the registry.
     *
     * @param registry Target {@link AgentRegistry}
     */
    public void loadAllIntoRegistry(AgentRegistry registry) {
        Objects.requireNonNull(registry, AgentConstants.ERR_AGENT_REGISTRY_NULL);

        String agentsDirEnv = System.getenv(AgentConstants.DEFAULT_AGENTS_DIR_ENV);
        if (agentsDirEnv != null && !agentsDirEnv.isBlank()) {
            Path agentsDirPath = Paths.get(agentsDirEnv);
            if (Files.exists(agentsDirPath) && Files.isDirectory(agentsDirPath)) {
                List<Agent> discovered = discoverAndLoad(agentsDirPath);
                discovered.forEach(registry::register);
                LOG.infof("Registered %d agents from %s", discovered.size(), agentsDirPath);
            }
        }
    }
}
