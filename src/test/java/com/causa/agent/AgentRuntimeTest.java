package com.causa.agent;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.agent.llm.ChatModelFactory;
import com.causa.agent.mcp.McpToolProviderFactory;
import com.causa.agent.registry.Agent;
import com.causa.agent.skills.SkillsToolProviderFactory;
import com.causa.agent.validation.Verdict;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import io.quarkus.runtime.StartupEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTest {

    private static final String YAML = """
            metadata: {name: diag, description: Diagnoses}
            spec:
              prompts: {system: prompts/system.md, task: prompts/task.md}
              llm: {}
              validation: {rules: true}
              operations: [run]
              limits: {timeoutSec: 30, maxToolCalls: 5}
            """;

    @TempDir
    Path dir;

    private void writeAgent(String yaml) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("agents/diag/prompts"));
        Files.writeString(folder.resolve("system.md"), "System.");
        Files.writeString(folder.resolve("task.md"), "Op {{operation}} on {{workload}} in {{namespace}}.");
        Files.writeString(dir.resolve("agents/diag/agent.yaml"), yaml);
    }

    private AgentRuntime runtime(String agentName, ScriptedChatModel model) {
        TestConfig config = TestConfig.openAi(null);
        config.name = agentName;
        config.definitionsDir = dir.resolve("agents").toString();
        ChatModelFactory models = new ChatModelFactory(config.build()) {
            @Override
            public dev.langchain4j.model.chat.ChatModel create(Agent.LlmConfig llm) {
                return model;
            }
        };
        AgentFactory factory = new AgentFactory(models,
                new McpToolProviderFactory(config.build()), new SkillsToolProviderFactory(config.build()));
        return new AgentRuntime(config.build(), factory);
    }

    private AgentRuntime started(String yaml, ScriptedChatModel model) throws IOException {
        writeAgent(yaml);
        AgentRuntime runtime = runtime("diag", model);
        runtime.onStart(new StartupEvent());
        return runtime;
    }

    private static AgentRequest request(String operation) {
        return new AgentRequest("run-1", "corr-1", "diag", operation,
                Map.of("workload", "cart", "namespace", "shop"), null);
    }

    @Test
    void withoutAgentNameNoAgentIsStarted() {
        AgentRuntime runtime = runtime(null, ScriptedChatModel.replying("{}"));

        runtime.onStart(new StartupEvent());

        assertThat(runtime.agentName()).isEmpty();
    }

    @Test
    void blankAgentNameIsTreatedAsUnset() {
        AgentRuntime runtime = runtime("  ", ScriptedChatModel.replying("{}"));

        runtime.onStart(new StartupEvent());

        assertThat(runtime.agentName()).isEmpty();
    }

    @Test
    void startsTheNamedAgent() throws IOException {
        assertThat(started(YAML, ScriptedChatModel.replying("{}")).agentName()).contains("diag");
    }

    @Test
    void aMissingDefinitionFailsStartup() {
        AgentRuntime runtime = runtime("ghost", ScriptedChatModel.replying("{}"));

        assertThatThrownBy(() -> runtime.onStart(new StartupEvent()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("agent.yaml not found");
        assertThat(runtime.agentName()).isEmpty();
    }

    @Test
    void anAgentWithoutLlmFailsStartup() throws IOException {
        writeAgent("metadata: {name: diag}\n");
        AgentRuntime runtime = runtime("diag", ScriptedChatModel.replying("{}"));

        assertThatThrownBy(() -> runtime.onStart(new StartupEvent())).isInstanceOf(IllegalArgumentException.class);
        assertThat(runtime.agentName()).isEmpty();
    }

    @Test
    void successfulRunCarriesIdsOutputAndVerifiedValidation() throws IOException {
        AgentRuntime runtime = started(YAML, ScriptedChatModel.replying("{\"rootCause\":\"oom\"}"));

        AgentResult result = runtime.run(request("run"));

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.id()).isEqualTo("run-1");
        assertThat(result.correlationId()).isEqualTo("corr-1");
        assertThat(result.agentName()).isEqualTo("diag");
        assertThat(result.operation()).isEqualTo("run");
        assertThat(result.output()).containsEntry(AgentFactory.OUTPUT_KEY, "{\"rootCause\":\"oom\"}");
        assertThat(result.validationResult().verdict()).isEqualTo(Verdict.VERIFIED);
        assertThat(result.error()).isNull();
        assertThat(result.startedAt()).isNotNull();
        assertThat(result.finishedAt()).isAfterOrEqualTo(result.startedAt());
    }

    @Test
    void taskPromptIsRenderedFromTheRequestInputAndOperation() throws IOException {
        ScriptedChatModel model = ScriptedChatModel.replying("{}");

        started(YAML, model).run(request("run"));

        assertThat(model.requests().get(0).messages()).anySatisfy(m -> assertThat(m).isInstanceOfSatisfying(
                UserMessage.class, u -> assertThat(u.singleText()).isEqualTo("Op run on cart in shop.")));
    }

    @Test
    void answerThatIsNotJsonIsStillReturnedButRejectedByValidation() throws IOException {
        AgentRuntime runtime = started(YAML, ScriptedChatModel.replying("the pod crashed"));

        AgentResult result = runtime.run(request("run"));

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.output()).containsEntry(AgentFactory.OUTPUT_KEY, "the pod crashed");
        assertThat(result.validationResult().verdict()).isEqualTo(Verdict.REJECTED);
    }

    @Test
    void noValidationConfiguredMeansNoValidationResult() throws IOException {
        AgentRuntime runtime = started(YAML.replace("  validation: {rules: true}\n", ""), ScriptedChatModel.replying("text"));

        assertThat(runtime.run(request("run")).validationResult()).isNull();
    }

    @Test
    void unsupportedOperationFailsWithoutCallingTheModel() throws IOException {
        ScriptedChatModel model = ScriptedChatModel.replying("{}");
        AgentRuntime runtime = started(YAML, model);

        AgentResult result = runtime.run(request("open-pr"));

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(result.error()).isEqualTo("Unsupported operation");
        assertThat(result.operation()).isEqualTo("open-pr");
        assertThat(model.requests()).isEmpty();
    }

    @Test
    void modelFailureBecomesAFailedResultWithoutLeakingTheCause() throws IOException {
        ScriptedChatModel model = new ScriptedChatModel(r -> {
            throw new IllegalStateException("secret-endpoint.internal refused");
        });
        AgentRuntime runtime = started(YAML, model);

        AgentResult result = runtime.run(request("run"));

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(result.error()).isEqualTo("Agent execution failed");
        assertThat(result.error()).doesNotContain("secret-endpoint");
        assertThat(result.output()).isEmpty();
    }

    @Test
    void aRunThatExceedsTheTimeoutIsReportedAsTimedOut() throws IOException {
        ScriptedChatModel slow = new ScriptedChatModel(r -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return AiMessage.from("{}");
        });
        AgentRuntime runtime = started(YAML.replace("timeoutSec: 30", "timeoutSec: 1"), slow);

        long begin = System.nanoTime();
        AgentResult result = runtime.run(request("run"));
        long elapsedMs = (System.nanoTime() - begin) / 1_000_000;

        assertThat(result.status()).isEqualTo(AgentResult.Status.TIMED_OUT);
        assertThat(result.error()).isEqualTo("Agent exceeded timeout");
        assertThat(elapsedMs).isLessThan(4_000);
    }

    @Test
    void nullRequestInputIsTreatedAsEmpty() throws IOException {
        AgentRuntime runtime = started(YAML, ScriptedChatModel.replying("{}"));

        AgentResult result = runtime.run(new AgentRequest("r", null, "diag", null, null, null));

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.operation()).isEqualTo("run");
    }
}
