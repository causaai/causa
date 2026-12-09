package com.causa.agent;

import com.causa.agent.llm.ChatModelFactory;
import com.causa.agent.mcp.McpTestSupport;
import com.causa.agent.mcp.McpToolProviderFactory;
import com.causa.agent.registry.Agent;
import com.causa.agent.registry.AgentLoader;
import com.causa.agent.skills.SkillsToolProviderFactory;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agentic.UntypedAgent;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentFactoryTest {

    @TempDir
    Path dir;

    private FakeMcpServer mcp;
    private McpToolProviderFactory mcpFactory;

    @AfterEach
    void tearDown() {
        if (mcpFactory != null) {
            McpTestSupport.close(mcpFactory);
        }
        if (mcp != null) {
            mcp.close();
        }
    }

    /** Factory whose model is the given scripted one. Real MCP and skills factories. */
    private AgentFactory factory(ScriptedChatModel model) {
        mcp = new FakeMcpServer("pods_list", "pods_log", "secrets_get");
        TestConfig config = new TestConfig().mcpServer("kubernetes", mcp.url());
        config.skillsDir = dir.resolve("skills").toString();
        mcpFactory = new McpToolProviderFactory(config.build());
        ChatModelFactory models = new ChatModelFactory(TestConfig.openAi(null).build()) {
            @Override
            public dev.langchain4j.model.chat.ChatModel create(Agent.LlmConfig llm) {
                return model;
            }
        };
        return new AgentFactory(models, mcpFactory, new SkillsToolProviderFactory(config.build()));
    }

    private Agent agent(String yaml) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("agents/diag"));
        Files.createDirectories(folder.resolve("prompts"));
        Files.writeString(folder.resolve("prompts/system.md"), "You are a diagnostics agent.");
        Files.writeString(folder.resolve("prompts/task.md"), "Check {{workload}}.");
        Files.writeString(folder.resolve("agent.yaml"), yaml);
        return AgentLoader.load(dir.resolve("agents"), "diag");
    }

    private void skill(String name) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("skills").resolve(name));
        Files.writeString(folder.resolve("SKILL.md"), "---\nname: " + name + "\ndescription: d\n---\nBody\n");
    }

    private Path agentDir() {
        return dir.resolve("agents/diag");
    }

    private static final String BASE = """
            metadata: {name: diag, description: Diagnoses}
            spec:
              prompts: {system: prompts/system.md, task: prompts/task.md}
              llm: {temperature: 0.1, maxTokens: 100}
            """;

    private static final String WITH_TOOLS = BASE + """
              mcpServers:
                - name: kubernetes
                  permissions: {read: [pods_list, pods_log]}
              skills: [triage]
              limits: {timeoutSec: 30, maxToolCalls: 5}
            """;

    @Test
    void buildsAnAgentThatAnswersFromTheModel() throws IOException {
        ScriptedChatModel model = ScriptedChatModel.replying("{\"rootCause\":\"oom\"}");

        UntypedAgent built = factory(model).create(agent(BASE), agentDir());
        Object answer = built.invoke(Map.of(AgentFactory.TASK_KEY, "Check cart."));

        assertThat(answer).isEqualTo("{\"rootCause\":\"oom\"}");
    }

    @Test
    void modelReceivesTheSystemPromptAndTheTaskAsTheUserMessage() throws IOException {
        ScriptedChatModel model = ScriptedChatModel.replying("{}");

        factory(model).create(agent(BASE), agentDir()).invoke(Map.of(AgentFactory.TASK_KEY, "Check cart."));

        List<ChatMessage> messages = model.requests().get(0).messages();
        assertThat(messages).anySatisfy(m -> assertThat(m).isInstanceOfSatisfying(SystemMessage.class,
                s -> assertThat(s.text()).isEqualTo("You are a diagnostics agent.")));
        assertThat(messages).anySatisfy(m -> assertThat(m).isInstanceOfSatisfying(UserMessage.class,
                u -> assertThat(u.singleText()).isEqualTo("Check cart.")));
    }

    @Test
    void modelIsOfferedOnlyPermittedMcpToolsAndTheSkillTool() throws IOException {
        skill("triage");
        ScriptedChatModel model = ScriptedChatModel.replying("{}");

        factory(model).create(agent(WITH_TOOLS), agentDir()).invoke(Map.of(AgentFactory.TASK_KEY, "go"));

        List<String> offered = model.requests().get(0).toolSpecifications().stream().map(ToolSpecification::name).toList();
        assertThat(offered).contains("pods_list", "pods_log").doesNotContain("secrets_get");
        assertThat(offered).hasSize(3); // plus the skills tool
    }

    @Test
    void toolCallsFromTheModelReachTheMcpServerAndTheResultGoesBack() throws IOException {
        skill("triage");
        ScriptedChatModel model = new ScriptedChatModel(request -> {
            boolean toolAnswered = request.messages().stream().anyMatch(m -> m instanceof ToolExecutionResultMessage);
            return toolAnswered
                    ? AiMessage.from("{\"rootCause\":\"done\"}")
                    : AiMessage.from(ToolExecutionRequest.builder().id("1").name("pods_list").arguments("{}").build());
        });

        Object answer = factory(model).create(agent(WITH_TOOLS), agentDir()).invoke(Map.of(AgentFactory.TASK_KEY, "go"));

        assertThat(answer).isEqualTo("{\"rootCause\":\"done\"}");
        assertThat(mcp.toolCallsMade()).containsExactly("pods_list");
        assertThat(model.requests()).hasSize(2);
        assertThat(model.requests().get(1).messages()).anySatisfy(m -> assertThat(m).isInstanceOfSatisfying(
                ToolExecutionResultMessage.class, t -> assertThat(t.text()).contains("result-of-pods_list")));
    }

    @Test
    void agentWithoutToolsGetsNoToolSpecifications() throws IOException {
        ScriptedChatModel model = ScriptedChatModel.replying("{}");

        factory(model).create(agent(BASE), agentDir()).invoke(Map.of(AgentFactory.TASK_KEY, "go"));

        assertThat(model.requests().get(0).toolSpecifications()).isNullOrEmpty();
    }

    @Test
    void definitionWithoutLlmIsRejected() throws IOException {
        Agent noLlm = agent("metadata: {name: diag}\n");

        assertThatThrownBy(() -> factory(ScriptedChatModel.replying("{}")).create(noLlm, agentDir()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has no llm block");
    }

    @Test
    void missingSkillFailsTheBuild() throws IOException {
        skill("some-other-skill");
        Agent definition = agent(WITH_TOOLS);

        assertThatThrownBy(() -> factory(ScriptedChatModel.replying("{}")).create(definition, agentDir()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("triage");
    }

    @Test
    void missingSkillsDirectoryFailsTheBuild() throws IOException {
        Agent definition = agent(WITH_TOOLS);

        assertThatThrownBy(() -> factory(ScriptedChatModel.replying("{}")).create(definition, agentDir()))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Failed to load skills");
    }

    @Test
    void taskTemplateIsReadFromThePromptFile() throws IOException {
        Agent definition = agent(BASE);

        assertThat(factory(ScriptedChatModel.replying("{}")).taskTemplate(definition, agentDir())).isEqualTo("Check {{workload}}.");
    }

    @Test
    void taskTemplateIsNullWhenAgentHasNoTaskPrompt() throws IOException {
        Agent definition = agent("metadata: {name: diag}\nspec:\n  llm: {}\n");

        assertThat(factory(ScriptedChatModel.replying("{}")).taskTemplate(definition, agentDir())).isNull();
    }

    @Test
    void promptPathThatEscapesTheAgentFolderIsRejected() throws IOException {
        Agent definition = agent("""
                metadata: {name: diag}
                spec:
                  prompts: {system: ../../../etc/passwd}
                  llm: {}
                """);

        assertThatThrownBy(() -> factory(ScriptedChatModel.replying("{}")).create(definition, agentDir()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("escapes the agent folder");
    }

    @Test
    void missingPromptFileIsReported() throws IOException {
        Agent definition = agent("""
                metadata: {name: diag}
                spec:
                  prompts: {system: prompts/nope.md}
                  llm: {}
                """);

        assertThatThrownBy(() -> factory(ScriptedChatModel.replying("{}")).create(definition, agentDir()))
                .isInstanceOf(java.io.UncheckedIOException.class)
                .hasMessageContaining("nope.md");
    }
}
