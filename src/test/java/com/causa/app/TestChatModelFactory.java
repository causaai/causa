package com.causa.app;

import com.causa.app.llm.ChatModelFactory;
import com.causa.app.llm.LlmConfig;
import com.causa.app.spec.AgentSpec;
import dev.langchain4j.model.chat.ChatModel;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

/** Replaces the Vertex AI factory in tests. The model is swapped per test via {@link #model}. */
@Alternative
@Priority(1)
@ApplicationScoped
public class TestChatModelFactory implements ChatModelFactory {

    public static volatile ChatModel model = new ScriptedChatModel("{\"greeting\":\"Hello, Ada! Nice to meet you.\",\"language\":\"en\"}");

    @Override
    public ChatModel create(String providerName, LlmConfig.Provider provider, AgentSpec.Llm llm, Integer maxTokens) {
        // Delegate through a lambda-like wrapper so a test can swap the model after the agent is built.
        return new ChatModel() {
            @Override
            public dev.langchain4j.model.chat.response.ChatResponse doChat(dev.langchain4j.model.chat.request.ChatRequest r) {
                return model.chat(r);
            }
        };
    }
}
