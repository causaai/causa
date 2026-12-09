package com.causa.app;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Deterministic ChatModel: returns scripted replies in order and records every request. */
public class ScriptedChatModel implements ChatModel {

    private final List<AiMessage> replies;
    private int next;
    public final List<List<ChatMessage>> requests = new CopyOnWriteArrayList<>();
    public final List<List<String>> toolNamesOffered = new CopyOnWriteArrayList<>();

    public ScriptedChatModel(String... replies) {
        this(java.util.Arrays.stream(replies).map(AiMessage::from).toList());
    }

    public ScriptedChatModel(List<AiMessage> replies) {
        this.replies = List.copyOf(replies);
    }

    /** A reply in which the model asks to call one tool. */
    public static AiMessage toolCall(String id, String name, String argumentsJson) {
        return AiMessage.from(dev.langchain4j.agent.tool.ToolExecutionRequest.builder()
                .id(id).name(name).arguments(argumentsJson).build());
    }

    @Override
    public synchronized ChatResponse doChat(ChatRequest request) {
        requests.add(new ArrayList<>(request.messages()));
        toolNamesOffered.add(request.toolSpecifications() == null ? List.of()
                : request.toolSpecifications().stream().map(t -> t.name()).toList());
        AiMessage reply = replies.get(Math.min(next++, replies.size() - 1));
        return ChatResponse.builder().aiMessage(reply).build();
    }
}
