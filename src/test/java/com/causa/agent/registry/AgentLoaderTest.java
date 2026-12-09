package com.causa.agent.registry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentLoaderTest {

    @TempDir
    Path dir;

    private void write(String agentFolder, String yaml) throws IOException {
        Path folder = Files.createDirectories(dir.resolve(agentFolder));
        Files.writeString(folder.resolve("agent.yaml"), yaml);
    }

    @Test
    void loadsAFullDefinition() throws IOException {
        write("diagnosis", """
                apiVersion: causa/v1
                kind: Agent
                metadata:
                  name: diagnosis
                  description: Finds root causes
                spec:
                  prompts:
                    system: prompts/system.md
                    task: prompts/task.md
                  llm:
                    ref: platform-default
                    temperature: 0.2
                    maxTokens: 1000
                  mcpServers:
                    - name: kubernetes
                      credentialRef: MCP_K8S_TOKEN
                      permissions:
                        read: [pods_list, pods_log]
                  skills: [kubernetes-diagnostics]
                  validation:
                    rules: true
                  operations: [run]
                  limits:
                    timeoutSec: 60
                    maxToolCalls: 5
                """);

        Agent agent = AgentLoader.load(dir, "diagnosis");

        assertThat(agent.name()).isEqualTo("diagnosis");
        assertThat(agent.description()).isEqualTo("Finds root causes");
        assertThat(agent.spec().prompts().system()).isEqualTo("prompts/system.md");
        assertThat(agent.spec().llm().temperature()).isEqualTo(0.2);
        assertThat(agent.spec().llm().maxTokens()).isEqualTo(1000);
        assertThat(agent.spec().mcpServers()).hasSize(1);
        assertThat(agent.spec().mcpServers().get(0).getAllowedTools()).containsExactly("pods_list", "pods_log");
        assertThat(agent.spec().skills()).containsExactly("kubernetes-diagnostics");
        assertThat(agent.spec().hasValidation()).isTrue();
        assertThat(agent.spec().validation().rules()).isTrue();
        assertThat(agent.spec().limits().timeoutSec()).isEqualTo(60);
        assertThat(agent.spec().limits().maxToolCalls()).isEqualTo(5);
    }

    @Test
    void ignoresUnknownFields() throws IOException {
        write("a", """
                metadata: {name: a}
                spec:
                  triggers: [alert]
                  somethingNew: true
                futureTopLevel: 1
                """);

        assertThat(AgentLoader.load(dir, "a").name()).isEqualTo("a");
    }

    @Test
    void appliesDefaultsWhenSectionsAreMissing() throws IOException {
        write("minimal", "metadata: {name: minimal}\n");

        Agent agent = AgentLoader.load(dir, "minimal");

        assertThat(agent.spec().operations()).containsExactly("run");
        assertThat(agent.spec().limits().timeoutSec()).isEqualTo(300);
        assertThat(agent.spec().limits().maxToolCalls()).isEqualTo(25);
        assertThat(agent.spec().mcpServers()).isEmpty();
        assertThat(agent.spec().skills()).isEmpty();
        assertThat(agent.spec().hasLlm()).isFalse();
        assertThat(agent.spec().hasValidation()).isFalse();
    }

    @Test
    void missingFileIsReported() throws IOException {
        Files.createDirectories(dir.resolve("empty"));

        assertThatThrownBy(() -> AgentLoader.load(dir, "empty"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("agent.yaml not found");
    }

    @Test
    void folderAndMetadataNameMustMatch() throws IOException {
        write("one", "metadata: {name: two}\n");

        assertThatThrownBy(() -> AgentLoader.load(dir, "one"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    void invalidYamlIsReported() throws IOException {
        write("bad", "metadata: [unclosed\n");

        assertThatThrownBy(() -> AgentLoader.load(dir, "bad")).isInstanceOf(UncheckedIOException.class);
    }

    @Test
    void agentDirRejectsTraversalAndBlankNames() {
        assertThatThrownBy(() -> AgentLoader.agentDir(dir, "../outside")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentLoader.agentDir(dir, "a/../../outside")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentLoader.agentDir(dir, "/etc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentLoader.agentDir(dir, ".")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentLoader.agentDir(dir, " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentLoader.agentDir(dir, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void agentDirResolvesInsideDefinitionsDir() {
        assertThat(AgentLoader.agentDir(dir, "diagnosis"))
                .isEqualTo(dir.toAbsolutePath().normalize().resolve("diagnosis"));
    }

    @Test
    void shippedTemplateLoads() {
        Agent agent = AgentLoader.load(Path.of("agents"), "_template");

        assertThat(agent.spec().hasLlm()).isTrue();
        assertThat(agent.spec().mcpServers()).isNotEmpty();
        assertThat(agent.spec().operations()).contains("run");
    }
}
