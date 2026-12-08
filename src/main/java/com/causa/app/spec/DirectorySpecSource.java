package com.causa.app.spec;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Reads agent folders from a directory (here: the agents/ folder on the classpath, i.e.
 * src/main/resources/agents, which also works from inside the packaged jar). Every sub-directory that contains an
 * agent.yaml is an agent. Directories starting with "_" (e.g. _template) are skipped.
 */
public final class DirectorySpecSource {

    /** A parsed spec together with the folder it came from. */
    public record Loaded(AgentSpec spec, Path dir) {}

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Path root;

    public DirectorySpecSource(Path root) {
        this.root = root;
    }

    /** Opens a folder on the classpath, including one inside a jar, as a Path. */
    public static DirectorySpecSource classpath(String folder) {
        try {
            java.net.URL url = Thread.currentThread().getContextClassLoader().getResource(folder);
            if (url == null) {
                throw new SpecException("Classpath folder '" + folder + "' not found (expected src/main/resources/" + folder + ")");
            }
            java.net.URI uri = url.toURI();
            if ("jar".equals(uri.getScheme())) {
                try {
                    java.nio.file.FileSystems.newFileSystem(uri, java.util.Map.of());
                } catch (java.nio.file.FileSystemAlreadyExistsException ignored) {
                    // already mounted by an earlier reload
                }
            }
            return new DirectorySpecSource(Path.of(uri));
        } catch (IOException | java.net.URISyntaxException e) {
            throw new SpecException("Cannot open classpath folder '" + folder + "': " + e.getMessage(), e);
        }
    }

    public List<Path> agentDirs() {
        if (!Files.isDirectory(root)) {
            throw new SpecException("Agents directory does not exist: " + root);
        }
        try (Stream<Path> s = Files.list(root)) {
            List<Path> dirs = new ArrayList<>();
            s.filter(Files::isDirectory)
                    .filter(d -> !d.getFileName().toString().startsWith("_"))
                    .filter(d -> Files.isRegularFile(d.resolve("agent.yaml")))
                    .sorted(Comparator.comparing(Path::toString))
                    .forEach(dirs::add);
            return dirs;
        } catch (IOException e) {
            throw new SpecException("Cannot list agents directory " + root, e);
        }
    }

    public Loaded load(Path dir) {
        Path file = dir.resolve("agent.yaml");
        try {
            try (var in = Files.newInputStream(file)) {
                return new Loaded(YAML.readValue(in, AgentSpec.class), dir);
            }
        } catch (IOException e) {
            throw new SpecException("Cannot parse " + file + ": " + e.getMessage(), e);
        }
    }
}
