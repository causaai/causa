package com.causa.app;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.agent.AgentBuilder;
import com.causa.app.spec.DirectorySpecSource;
import com.causa.app.spec.SpecException;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A broken ruleset must fail the agent build, so a bad agent can never serve a request. */
@QuarkusTest
class RulesetBuildTest {

    @Inject
    AgentBuilder builder;

    private static Path copyOfHelloWorld(Path into) throws IOException {
        Path source = DirectorySpecSource.classpath("agents").agentDirs().stream()
                .filter(d -> d.getFileName().toString().equals("hello-world")).findFirst().orElseThrow();
        Path target = into.resolve("hello-world");
        try (Stream<Path> files = Files.walk(source)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                Path to = target.resolve(source.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(to);
                } else {
                    Files.copy(p, to);
                }
            }
        }
        return target;
    }

    private SpecException buildWith(Path dir, String ruleset) throws IOException {
        Files.writeString(dir.resolve("rulesets/greeting.yml"), ruleset);
        var loaded = new DirectorySpecSource(dir.getParent()).load(dir);
        return assertThrows(SpecException.class, () -> builder.build(loaded));
    }

    @Test
    void theShippedAgentBuilds(@TempDir Path tmp) throws IOException {
        Path dir = copyOfHelloWorld(tmp);
        assertNotNull(builder.build(new DirectorySpecSource(tmp).load(dir)));
    }

    @Test
    void rulesetUsingAnInputFieldTheSchemaDoesNotDeclareIsRejected(@TempDir Path tmp) throws IOException {
        SpecException e = buildWith(copyOfHelloWorld(tmp), """
                rules:
                  - { id: a, output: { path: /greeting, contains: "${input.nickname}" } }
                """);
        assertTrue(e.getMessage().contains("nickname"), e.getMessage());
    }

    @Test
    void malformedRulesetIsRejected(@TempDir Path tmp) throws IOException {
        SpecException e = buildWith(copyOfHelloWorld(tmp), "rules:\n  - { id: a, output: { path: /greeting, equal: x } }");
        assertTrue(e.getMessage().contains("unknown key 'equal'"), e.getMessage());
    }

    @Test
    void missingRulesetFileIsRejected(@TempDir Path tmp) throws IOException {
        Path dir = copyOfHelloWorld(tmp);
        Files.delete(dir.resolve("rulesets/greeting.yml"));
        var loaded = new DirectorySpecSource(tmp).load(dir);
        assertThrows(SpecException.class, () -> builder.build(loaded));
    }

    @Test
    void scmAgentWithRulesetSelectionBuildsSuccessfully(@TempDir Path tmp) {
        Path scmDir = DirectorySpecSource.classpath("agents").agentDirs().stream()
                .filter(d -> d.getFileName().toString().equals("scm-agent")).findFirst().orElseThrow();
        assertNotNull(builder.build(new DirectorySpecSource(scmDir.getParent()).load(scmDir)));
    }

    @Test
    void invalidSelectPointerIsRejected(@TempDir Path tmp) throws IOException {
        Path dir = copyOfHelloWorld(tmp);
        String agentYaml = Files.readString(dir.resolve("agent.yaml"));
        String withBadSelect = agentYaml.replace("validation:", "validation:\n  select:\n    by: change_type\n    CODE: [greeting]");
        Files.writeString(dir.resolve("agent.yaml"), withBadSelect);
        var loaded = new DirectorySpecSource(tmp).load(dir);
        SpecException e = assertThrows(SpecException.class, () -> builder.build(loaded));
        assertTrue(e.getMessage().contains("must be a valid JSON Pointer"), e.getMessage());
    }

    @Test
    void malformedSelectPointerEscapeIsRejected(@TempDir Path tmp) throws IOException {
        Path dir = copyOfHelloWorld(tmp);
        String agentYaml = Files.readString(dir.resolve("agent.yaml"));
        String withBadSelect = agentYaml.replace("validation:", "validation:\n  select:\n    by: /change~2type\n    CODE: [greeting]");
        Files.writeString(dir.resolve("agent.yaml"), withBadSelect);
        var loaded = new DirectorySpecSource(tmp).load(dir);
        SpecException e = assertThrows(SpecException.class, () -> builder.build(loaded));
        assertTrue(e.getMessage().contains("must be a valid JSON Pointer"), e.getMessage());
    }

    @Test
    void selectMappingWithInvalidValueTypeIsRejected(@TempDir Path tmp) throws IOException {
        Path dir = copyOfHelloWorld(tmp);
        String agentYaml = Files.readString(dir.resolve("agent.yaml"));
        String withBadSelect = agentYaml.replace("validation:", "validation:\n  select:\n    by: /change_type\n    CODE: 42");
        Files.writeString(dir.resolve("agent.yaml"), withBadSelect);
        assertThrows(SpecException.class, () -> new DirectorySpecSource(tmp).load(dir));
    }

    @Test
    void selectReferencingUnknownRulesetIsRejected(@TempDir Path tmp) throws IOException {
        Path dir = copyOfHelloWorld(tmp);
        String agentYaml = Files.readString(dir.resolve("agent.yaml"));
        String withUnknownRuleset = agentYaml.replace("validation:", "validation:\n  select:\n    by: /change_type\n    CODE: [non_existent]");
        Files.writeString(dir.resolve("agent.yaml"), withUnknownRuleset);
        var loaded = new DirectorySpecSource(tmp).load(dir);
        SpecException e = assertThrows(SpecException.class, () -> builder.build(loaded));
        assertTrue(e.getMessage().contains("unknown ruleset"), e.getMessage());
    }
}
