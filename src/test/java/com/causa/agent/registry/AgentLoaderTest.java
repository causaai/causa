package com.causa.agent.registry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentLoaderTest {

    private AgentLoader loader;

    @BeforeEach
    void setUp() {
        loader = new AgentLoader();
    }

    @Test
    void shouldLoadAgentFromValidYamlString() throws IOException {
        String yaml = """
                apiVersion: causa/v1
                kind: Agent
                metadata:
                  name: diagnosis
                  description: Diagnoses runtime issues
                spec:
                  prompts:
                    system: prompts/diagnosis_system.md
                    task: prompts/diagnosis_task.md
                  llm:
                    ref: platform-default
                    temperature: 0.1
                    maxTokens: 4096
                  workflows:
                    - fetch-alert-context
                  mcpServers:
                    - name: kubernetes
                      credentialRef: K8S_TOKEN
                      permissions:
                        pods:
                          - get_pod_logs
                          - get_pod_events
                  skills:
                    - kubernetes-diagnostics
                  rules:
                    - OOMKilledDetector
                  validation:
                    llm: true
                    rules: true
                    aggregate: WEIGHTED_AVERAGE
                  operations:
                    - run
                    - verify
                  input:
                    schema: schemas/diagnosis_input.json
                  output:
                    schema: schemas/diagnosis_output.json
                  limits:
                    timeoutSec: 180
                    maxToolCalls: 20
                """;

        Agent agent = loader.loadFromYaml(yaml);

        assertThat(agent).isNotNull();
        assertThat(agent.apiVersion()).isEqualTo("causa/v1");
        assertThat(agent.kind()).isEqualTo("Agent");
        assertThat(agent.name()).isEqualTo("diagnosis");
        assertThat(agent.description()).isEqualTo("Diagnoses runtime issues");

        assertThat(agent.spec().prompts().system()).isEqualTo("prompts/diagnosis_system.md");
        assertThat(agent.spec().prompts().task()).isEqualTo("prompts/diagnosis_task.md");
        assertThat(agent.spec().llm().ref()).isEqualTo("platform-default");
        assertThat(agent.spec().llm().temperature()).isEqualTo(0.1);
        assertThat(agent.spec().llm().maxTokens()).isEqualTo(4096);
        assertThat(agent.spec().workflows()).containsExactly("fetch-alert-context");
        assertThat(agent.spec().skills()).containsExactly("kubernetes-diagnostics");
        assertThat(agent.spec().rules()).containsExactly("OOMKilledDetector");
        assertThat(agent.spec().validation().llm()).isTrue();
        assertThat(agent.spec().validation().rules()).isTrue();
        assertThat(agent.spec().operations()).containsExactly("run", "verify");
        assertThat(agent.spec().limits().timeoutSec()).isEqualTo(180);
        assertThat(agent.spec().limits().maxToolCalls()).isEqualTo(20);

        assertThat(agent.spec().mcpServers()).hasSize(1);
        Agent.McpServerConfig mcp = agent.spec().mcpServers().get(0);
        assertThat(mcp.name()).isEqualTo("kubernetes");
        assertThat(mcp.credentialRef()).isEqualTo("K8S_TOKEN");
        assertThat(mcp.getAllowedTools()).containsExactlyInAnyOrder("get_pod_logs", "get_pod_events");
        assertThat(mcp.isToolAllowed("get_pod_logs")).isTrue();
        assertThat(mcp.isToolAllowed("delete_pod")).isFalse();
    }

    @Test
    void shouldLoadAgentFromInputStream() throws IOException {
        String yaml = """
                apiVersion: causa/v1
                kind: Agent
                metadata:
                  name: perf
                  description: Performance tuning agent
                spec:
                  limits:
                    timeoutSec: 60
                """;

        try (ByteArrayInputStream is = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8))) {
            Agent agent = loader.loadFromInputStream(is);
            assertThat(agent.name()).isEqualTo("perf");
            assertThat(agent.description()).isEqualTo("Performance tuning agent");
            assertThat(agent.spec().limits().timeoutSec()).isEqualTo(60);
        }
    }

    @Test
    void shouldLoadAgentFromFilePath(@TempDir Path tempDir) throws IOException {
        Path profilePath = tempDir.resolve("profile.yaml");
        Files.writeString(profilePath, """
                apiVersion: causa/v1
                kind: Agent
                metadata:
                  name: scm
                  description: Source code PR agent
                """);

        Agent agent = loader.loadFromPath(profilePath);
        assertThat(agent.name()).isEqualTo("scm");
        assertThat(agent.description()).isEqualTo("Source code PR agent");
    }

    @Test
    void shouldDiscoverAndLoadAgentsInDirectoryTree(@TempDir Path tempDir) throws IOException {
        Path diagDir = Files.createDirectories(tempDir.resolve("diagnosis"));
        Files.writeString(diagDir.resolve("profile.yaml"), """
                metadata:
                  name: diagnosis
                  description: Diagnosis agent
                """);

        Path scmDir = Files.createDirectories(tempDir.resolve("scm"));
        Files.writeString(scmDir.resolve("agent.yaml"), """
                metadata:
                  name: scm
                  description: SCM agent
                """);

        List<Agent> agents = loader.discoverAndLoad(tempDir);

        assertThat(agents).hasSize(2);
        assertThat(agents).extracting(Agent::name).containsExactlyInAnyOrder("diagnosis", "scm");
    }

    @Test
    void shouldRejectInvalidOrMissingFilePath() {
        assertThatThrownBy(() -> loader.loadFromPath(Path.of("nonexistent-path-12345.yaml")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
