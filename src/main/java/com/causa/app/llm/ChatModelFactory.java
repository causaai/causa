package com.causa.app.llm;

import com.causa.app.spec.AgentSpec;
import dev.langchain4j.model.chat.ChatModel;

/** Builds the LangChain4j ChatModel for an agent from its provider config. */
public interface ChatModelFactory {
    ChatModel create(String providerName, LlmConfig.Provider provider, AgentSpec.Llm llm, Integer maxTokens);
}
