package com.causa.agent;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** A {@link ChatModel} that answers from a script and records every request it receives. */
public final class ScriptedChatModel implements ChatModel {

    private final Function<ChatRequest, AiMessage> script;
    private final List<ChatRequest> requests = new ArrayList<>();

    public ScriptedChatModel(Function<ChatRequest, AiMessage> script) {
        this.script = script;
    }

    /** Always answers with the same text. */
    public static ScriptedChatModel replying(String text) {
        return new ScriptedChatModel(request -> AiMessage.from(text));
    }

    @Override
    public synchronized ChatResponse doChat(ChatRequest request) {
        requests.add(request);
        return ChatResponse.builder().aiMessage(script.apply(request)).build();
    }

    public synchronized List<ChatRequest> requests() {
        return List.copyOf(requests);
    }
}
