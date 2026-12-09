package com.causa.agent.llm;

import com.causa.agent.TestConfig;
import com.causa.agent.registry.Agent;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatModelFactoryTest {

    private static final Agent.LlmConfig LLM = new Agent.LlmConfig(null, 0.1, 100);

    private static ChatModelFactory factory(TestConfig config) {
        return new ChatModelFactory(config.build());
    }

    @Test
    void buildsOpenAiModelForOpenAiCompatibleEndpoint() {
        assertThat(factory(TestConfig.openAi("http://127.0.0.1:9/v1")).create(LLM)).isInstanceOf(OpenAiChatModel.class);
    }

    @Test
    void buildsAnthropicModel() {
        TestConfig c = new TestConfig();
        c.provider = "anthropic";
        c.modelName = "claude";
        c.apiKey = "dummy";

        assertThat(factory(c).create(LLM)).isInstanceOf(AnthropicChatModel.class);
    }

    @Test
    void providerNameIsCaseInsensitive() {
        TestConfig c = TestConfig.openAi("http://127.0.0.1:9/v1");
        c.provider = "OpenAI";

        assertThat(factory(c).create(LLM)).isInstanceOf(OpenAiChatModel.class);
    }

    @Test
    void missingProviderIsReportedByEnvName() {
        TestConfig c = TestConfig.openAi(null);
        c.provider = null;

        assertThatThrownBy(() -> factory(c).create(LLM))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("LLM_PROVIDER is not set");
    }

    @Test
    void missingModelIsReportedByEnvName() {
        TestConfig c = TestConfig.openAi(null);
        c.modelName = " ";

        assertThatThrownBy(() -> factory(c).create(LLM)).hasMessage("LLM_MODEL_NAME is not set");
    }

    @Test
    void missingApiKeyIsReportedForKeyedProviders() {
        TestConfig openai = TestConfig.openAi(null);
        openai.apiKey = null;
        TestConfig anthropic = TestConfig.openAi(null);
        anthropic.provider = "anthropic";
        anthropic.apiKey = "";

        assertThatThrownBy(() -> factory(openai).create(LLM)).hasMessage("LLM_API_KEY is not set");
        assertThatThrownBy(() -> factory(anthropic).create(LLM)).hasMessage("LLM_API_KEY is not set");
    }

    @Test
    void unsupportedProviderIsRejected() {
        TestConfig c = TestConfig.openAi(null);
        c.provider = "ollama";

        assertThatThrownBy(() -> factory(c).create(LLM))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported LLM provider");
    }

    @Test
    void vertexNeedsProjectAndCredentials() {
        TestConfig c = new TestConfig();
        c.provider = "vertex-ai-anthropic";
        c.modelName = "claude";

        assertThatThrownBy(() -> factory(c).create(LLM)).hasMessage("VERTEX_PROJECT_ID is not set");

        c.vertexProject = "proj";
        assertThatThrownBy(() -> factory(c).create(LLM)).hasMessage("GOOGLE_APPLICATION_CREDENTIALS is not set");
    }

    @Test
    void vertexRejectsCredentialsThatAreNotBase64OrNotAdcJson() {
        TestConfig c = new TestConfig();
        c.provider = "vertex-ai-anthropic";
        c.modelName = "claude";
        c.vertexProject = "proj";

        c.vertexCredentials = "%%% not base64 %%%";
        assertThatThrownBy(() -> factory(c).create(LLM)).hasMessage("GOOGLE_APPLICATION_CREDENTIALS is not valid Base64");

        c.vertexCredentials = Base64.getEncoder().encodeToString("not json".getBytes());
        assertThatThrownBy(() -> factory(c).create(LLM)).hasMessage("GOOGLE_APPLICATION_CREDENTIALS is not a valid ADC JSON");
    }

    @Test
    void errorMessagesNeverContainTheSecretValue() {
        TestConfig c = new TestConfig();
        c.provider = "vertex-ai-anthropic";
        c.modelName = "claude";
        c.vertexProject = "proj";
        c.vertexCredentials = "SECRET-VALUE-%%%";

        assertThatThrownBy(() -> factory(c).create(LLM)).message().doesNotContain("SECRET-VALUE");
    }

    @Test
    void llmIsRequired() {
        assertThatThrownBy(() -> factory(TestConfig.openAi(null)).create(null)).isInstanceOf(NullPointerException.class);
    }
}
