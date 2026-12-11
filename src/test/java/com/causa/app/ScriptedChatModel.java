package com.causa.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.nio.file.Files;
import java.nio.file.Path;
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

    public static ScriptedChatModel fromFakeLlmJson(String json) {
        ObjectMapper mapper = new ObjectMapper();
        try {
            JsonNode root = mapper.readTree(json);
            JsonNode turns = root.get("turns");
            List<AiMessage> replies = new ArrayList<>();
            if (turns != null && turns.isArray()) {
                int idCounter = 1;
                for (JsonNode turn : turns) {
                    if (turn.has("tool_calls")) {
                        List<ToolExecutionRequest> toolReqs = new ArrayList<>();
                        for (JsonNode tc : turn.get("tool_calls")) {
                            String name = tc.path("name").asText();
                            JsonNode args = tc.get("arguments");
                            String argsStr = args == null ? "{}" : args.isTextual() ? args.asText() : args.toString();
                            toolReqs.add(ToolExecutionRequest.builder()
                                    .id("call_" + (idCounter++))
                                    .name(name)
                                    .arguments(argsStr)
                                    .build());
                        }
                        replies.add(AiMessage.from(toolReqs));
                    } else if (turn.has("final")) {
                        JsonNode fin = turn.get("final");
                        String finStr = fin.isTextual() ? fin.asText() : fin.toString();
                        replies.add(AiMessage.from(finStr));
                    }
                }
            }
            return new ScriptedChatModel(replies);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse fake-llm.json: " + e.getMessage(), e);
        }
    }

    public static ScriptedChatModel fromFakeLlmFile(Path path) {
        try {
            return fromFakeLlmJson(Files.readString(path));
        } catch (Exception e) {
            throw new RuntimeException("Failed to read " + path + ": " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized ChatResponse doChat(ChatRequest request) {
        requests.add(new ArrayList<>(request.messages()));
        toolNamesOffered.add(request.toolSpecifications() == null ? List.of()
                : request.toolSpecifications().stream().map(t -> t.name()).toList());
        if (request.messages().size() == 1
                && request.messages().getFirst() instanceof dev.langchain4j.data.message.UserMessage um
                && um.singleText().contains("Answer YES or NO")) {
            return ChatResponse.builder().aiMessage(AiMessage.from("YES\nFix addresses the diagnosed root cause.")).build();
        }
        AiMessage reply = replies.get(Math.min(next++, replies.size() - 1));
        return ChatResponse.builder().aiMessage(reply).build();
    }
}
