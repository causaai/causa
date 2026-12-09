package com.causa.app.orchestrator;

import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Loads the workflow files orchestrator/workflows/DEMO_*.yaml from the classpath. It reads nothing else: the
 * orchestrator is not an agent folder and has no agent.yaml.
 */
@ApplicationScoped
public class WorkflowDefinitionLoader {

    private static final Pattern NAME = Pattern.compile("DEMO_\\d+");
    private static final Set<String> ON_SUCCESS = Set.of("next", "complete");
    private static final Set<String> ON_FAILURE = Set.of("abort");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** Loads and validates one workflow, e.g. {@code load("DEMO_1")}. */
    public WorkflowDefinition load(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new SpecException("Unknown workflow '" + name + "' (expected DEMO_<n>)");
        }
        String resource = "orchestrator/workflows/" + name + ".yaml";
        WorkflowDefinition definition;
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new SpecException("Workflow file not found on the classpath: " + resource);
            }
            definition = YAML.readValue(in, WorkflowDefinition.class);
        } catch (IOException e) {
            throw new SpecException("Cannot parse " + resource + ": " + e.getMessage(), e);
        }
        validate(name, definition);
        return definition;
    }

    static void validate(String expectedName, WorkflowDefinition d) {
        if (!expectedName.equals(d.name())) {
            throw new SpecException("Workflow " + expectedName + ": name field is '" + d.name() + "'");
        }
        if (d.steps().isEmpty()) {
            throw new SpecException("Workflow " + expectedName + ": no steps");
        }
        for (int i = 0; i < d.steps().size(); i++) {
            WorkflowStep s = d.steps().get(i);
            String at = "Workflow " + expectedName + " step " + (i + 1) + ": ";
            if ((s.agent() == null) == (s.action() == null)) {
                throw new SpecException(at + "set exactly one of 'agent' or 'action'");
            }
            if (s.action() != null && !WorkflowEngine.ACTIONS.contains(s.action())) {
                throw new SpecException(at + "unknown action '" + s.action() + "' (known: " + WorkflowEngine.ACTIONS + ")");
            }
            if (!ON_SUCCESS.contains(s.onSuccess())) {
                throw new SpecException(at + "onSuccess must be one of " + ON_SUCCESS);
            }
            if (!ON_FAILURE.contains(s.onFailure())) {
                throw new SpecException(at + "onFailure must be one of " + ON_FAILURE);
            }
        }
    }
}
