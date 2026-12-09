package com.causa.agent.llm;

import com.causa.agent.config.AgentRuntimeConfig;
import com.causa.agent.registry.Agent;
import com.google.auth.oauth2.GoogleCredentials;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.vertexai.anthropic.VertexAiAnthropicChatModel;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;

/**
 * Builds the {@link ChatModel} for an agent.
 * <p>
 * Temperature and max tokens come from {@code llm.*} in agent.yaml. Provider, model, endpoint and credentials come
 * from {@link AgentRuntimeConfig.Llm}, which uses the same env vars as Causa's own LLM config. {@code llm.ref} is a
 * name for the platform LLM. Every ref resolves to that single configuration for now.
 */
@ApplicationScoped
public class ChatModelFactory {

    public static final String ANTHROPIC = "anthropic";
    public static final String VERTEX_AI_ANTHROPIC = "vertex-ai-anthropic";
    public static final String OPENAI = "openai";

    private final AgentRuntimeConfig.Llm config;

    @Inject
    public ChatModelFactory(AgentRuntimeConfig config) {
        this.config = Objects.requireNonNull(config, "config").llm();
    }

    public ChatModel create(Agent.LlmConfig llm) {
        Objects.requireNonNull(llm, "llm");
        String provider = config.provider().map(p -> p.toLowerCase(Locale.ROOT)).orElseThrow(
                () -> new IllegalStateException("LLM_PROVIDER is not set"));
        String model = required(config.modelName().orElse(null), "LLM_MODEL_NAME");
        Duration timeout = Duration.ofSeconds(config.timeoutSeconds());

        return switch (provider) {
            case ANTHROPIC -> AnthropicChatModel.builder()
                    .apiKey(required(config.apiKey().orElse(null), "LLM_API_KEY"))
                    .baseUrl(config.baseUrl().orElse(null))
                    .modelName(model)
                    .temperature(llm.temperature())
                    .maxTokens(llm.maxTokens())
                    .timeout(timeout)
                    .cacheSystemMessages(true)
                    .build();
            case VERTEX_AI_ANTHROPIC -> VertexAiAnthropicChatModel.builder()
                    .project(required(config.vertex().projectId().orElse(null), "VERTEX_PROJECT_ID"))
                    .location(config.vertex().location())
                    .modelName(model)
                    .temperature(llm.temperature())
                    .maxTokens(llm.maxTokens())
                    .credentials(adcCredentials(required(
                            config.vertex().credentials().orElse(null), "GOOGLE_APPLICATION_CREDENTIALS")))
                    .build();
            case OPENAI -> OpenAiChatModel.builder()
                    .apiKey(required(config.apiKey().orElse(null), "LLM_API_KEY"))
                    .baseUrl(config.baseUrl().orElse(null))
                    .modelName(model)
                    .temperature(llm.temperature())
                    .maxTokens(llm.maxTokens())
                    .timeout(timeout)
                    .build();
            default -> throw new IllegalArgumentException("Unsupported LLM provider: '" + provider + "'");
        };
    }

    /** Decodes a Base64 ADC JSON in memory, so no file or mount is needed on the pod (same as Causa). */
    private static GoogleCredentials adcCredentials(String base64) {
        try {
            byte[] json = Base64.getDecoder().decode(base64.replaceAll("\\s", ""));
            return GoogleCredentials.fromStream(new ByteArrayInputStream(json));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("GOOGLE_APPLICATION_CREDENTIALS is not valid Base64");
        } catch (IOException e) {
            throw new IllegalStateException("GOOGLE_APPLICATION_CREDENTIALS is not a valid ADC JSON");
        }
    }

    private static String required(String value, String envName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(envName + " is not set");
        }
        return value;
    }
}
