package com.causa.app.agent;

import com.causa.app.mcp.McpConnector;
import com.causa.app.mcp.ToolPolicy;
import com.causa.app.mcp.ToolSet;
import com.causa.app.prompt.PromptRenderer;
import com.causa.app.spec.AgentSpec;
import com.causa.app.validation.ValidationEngine;
import com.causa.app.validation.ValidationResult;
import com.causa.app.validation.Verdict;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.ValidationMessage;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An immutable, thread-safe runnable agent: validates input, renders the prompts, calls the model
 * and validates the answer against the output schema, asking the model to correct it on failure.
 */
public final class AgentInstance {

    /** Total model calls allowed per run: the first answer plus one correction (schema or ruleset failure). */
    static final int MAX_ATTEMPTS = 2;

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern FENCE = Pattern.compile("\\A```[a-zA-Z]*\\R(.*?)\\R?```\\s*\\z", Pattern.DOTALL);

    private final AgentSpec spec;
    private final ChatModel model;
    private final String systemPrompt;
    private final String taskTemplate;
    private final JsonSchema inputSchema;
    private final JsonSchema outputSchema;
    private final JsonNode inputSchemaNode;
    private final McpConnector mcp;
    private final List<String> servers;
    private final ToolPolicy policy;
    private final int maxToolCalls;
    private final int maxResultBytes;
    private final int maxToolIterations;
    /** Null when the agent defines no rulesets. */
    private final ValidationEngine validation;

    public AgentInstance(AgentSpec spec, ChatModel model, String systemPrompt, String taskTemplate,
                         JsonNode inputSchemaNode, JsonSchema inputSchema, JsonSchema outputSchema,
                         McpConnector mcp, List<String> servers, ToolPolicy policy,
                         int maxToolCalls, int maxResultBytes, int maxToolIterations,
                         ValidationEngine validation) {
        this.validation = validation;
        this.mcp = mcp;
        this.servers = servers;
        this.policy = policy;
        this.maxToolCalls = maxToolCalls;
        this.maxResultBytes = maxResultBytes;
        this.maxToolIterations = maxToolIterations;
        this.spec = spec;
        this.model = model;
        this.systemPrompt = systemPrompt;
        this.taskTemplate = taskTemplate;
        this.inputSchemaNode = inputSchemaNode;
        this.inputSchema = inputSchema;
        this.outputSchema = outputSchema;
    }

    public AgentSpec spec() {
        return spec;
    }

    public ToolPolicy policy() {
        return policy;
    }

    /** A fresh per-run view of the tools; used by the demo endpoints as well as by run(). */
    public ToolSet newToolSet() {
        return new ToolSet(mcp, servers, policy, maxToolCalls, maxResultBytes);
    }

    public AgentResult run(JsonNode rawInput) {
        ObjectNode input = withDefaults(rawInput);
        List<String> inputErrors = errors(inputSchema, input);
        if (!inputErrors.isEmpty()) {
            throw new AgentInputException(inputErrors);
        }

        Map<String, Object> vars = new java.util.HashMap<>();
        input.fields().forEachRemaining(e -> vars.put(e.getKey(), e.getValue().isValueNode() ? e.getValue().asText() : e.getValue().toString()));
        String task = PromptRenderer.render(taskTemplate, vars);

        List<ChatMessage> messages = new ArrayList<>();
        messages.add(SystemMessage.from(systemPrompt));
        messages.add(UserMessage.from(task));

        ToolSet tools = newToolSet();
        List<ToolSpecification> visible = servers.isEmpty() ? List.of() : tools.visibleTools();
        if (!tools.unavailableServers().isEmpty()) {
            messages.set(1, UserMessage.from(task + "\n\n# Unavailable sources\nThese MCP servers were unreachable at the start of this run: "
                    + String.join(", ", tools.unavailableServers())
                    + ". Treat their signals as missing: note them in `llm_notes` and lower the confidence accordingly."));
        }
        int toolRounds = 0;

        List<String> lastErrors = List.of();
        String lastRaw = "";
        AgentResult fallback = null; // an earlier, schema-valid, non-blocked answer that a failed retry must not lose
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            // Tool loop: the model may ask for tools; every request goes through the ToolSet (policy, limits, trace).
            ChatResponse response = chat(messages, visible);
            while (response.aiMessage().hasToolExecutionRequests()) {
                if (++toolRounds > maxToolIterations) {
                    throw new AgentOutputException(List.of("exceeded max_tool_iterations (" + maxToolIterations + ")"),
                            response.aiMessage().text() == null ? "" : response.aiMessage().text());
                }
                messages.add(response.aiMessage());
                for (ToolExecutionRequest req : response.aiMessage().toolExecutionRequests()) {
                    String text = tools.call(req.id(), req.name(), req.arguments());
                    messages.add(ToolExecutionResultMessage.from(req, text));
                }
                response = chat(messages, visible);
            }
            lastRaw = response.aiMessage().text() == null ? "" : response.aiMessage().text();
            JsonNode parsed;
            try {
                parsed = JSON.readTree(stripFence(lastRaw));
                if (parsed == null || parsed.isMissingNode()) {
                    throw new IllegalArgumentException("empty response");
                }
            } catch (Exception e) {
                lastErrors = List.of("response is not valid JSON: " + e.getMessage());
                messages.add(AiMessage.from(lastRaw));
                messages.add(UserMessage.from(correction(lastErrors)));
                continue;
            }
            lastErrors = errors(outputSchema, parsed);
            if (lastErrors.isEmpty()) {
                ValidationResult verdict = validation == null ? null : validation.validate(parsed, input, tools.trace());
                JsonNode outputWithReport = splitConfidence(withValidationReport(parsed, verdict));
                AgentResult result = AgentResult.of(spec.id(), spec.version(), input, outputWithReport, attempt, tools.trace(), verdict);
                if (verdict == null || verdict.verdict() == Verdict.VERIFIED) {
                    return result;
                }
                if (attempt == MAX_ATTEMPTS) {
                    if (verdict.blocked()) {
                        throw new AgentOutputException("Model output was rejected by the validation rulesets: "
                                + String.join("; ", verdict.problems()), verdict.problems(), lastRaw);
                    }
                    return result;
                }
                // not verified and a correction is still available: tell the model exactly which rules failed
                if (!verdict.blocked()) {
                    fallback = result;
                }
                lastErrors = verdict.problems();
            }
            messages.add(AiMessage.from(lastRaw));
            messages.add(UserMessage.from(correction(lastErrors)));
        }
        if (fallback != null) {
            return fallback;
        }
        throw new AgentOutputException(lastErrors, lastRaw);
    }

    private ChatResponse chat(List<ChatMessage> messages, List<ToolSpecification> tools) {
        ChatRequest.Builder b = ChatRequest.builder().messages(List.copyOf(messages));
        if (!tools.isEmpty()) {
            b.toolSpecifications(tools);
        }
        return model.chat(b.build());
    }

    private static String correction(List<String> errors) {
        return "Your previous answer failed validation: " + String.join("; ", errors)
                + ". Return corrected JSON only.";
    }

    /** Attaches the validation report with evidences to the output when validation was performed. */
    private static JsonNode withValidationReport(JsonNode parsed, ValidationResult verdict) {
        if (verdict != null && parsed instanceof ObjectNode obj) {
            ObjectNode copy = obj.deepCopy();
            ObjectNode report = JSON.createObjectNode();
            report.put("verdict", verdict.verdict().name());
            report.put("score", verdict.score());
            report.put("action", verdict.action());
            report.set("evidences", JSON.valueToTree(verdict.rules()));
            copy.set("validation", report);
            return copy;
        }
        return parsed;
    }

    /**
     * Serves the confidence the way Causa's diagnostic response does: {@code rca_confidence_score} (number) and
     * {@code confidence_summary} (the summary text) as two fields in place of the model's combined
     * {@code confidence_summary} object. The model, the output schema and the rulesets keep the combined object.
     * Output without that object is returned unchanged.
     */
    private static JsonNode splitConfidence(JsonNode output) {
        JsonNode summary = output.get("confidence_summary");
        if (!(output instanceof ObjectNode obj) || summary == null || !summary.isObject()
                || !summary.has("rca_confidence_score") || !summary.has("summary_text")) {
            return output;
        }
        ObjectNode result = JSON.createObjectNode();
        obj.fields().forEachRemaining(e -> {
            if (e.getKey().equals("confidence_summary")) {
                result.set("rca_confidence_score", summary.get("rca_confidence_score"));
                result.set("confidence_summary", summary.get("summary_text"));
            } else {
                result.set(e.getKey(), e.getValue());
            }
        });
        return result;
    }

    /** Fills top-level properties that the input schema declares with a default. */
    private ObjectNode withDefaults(JsonNode rawInput) {
        ObjectNode copy = rawInput != null && rawInput.isObject()
                ? ((ObjectNode) rawInput).deepCopy()
                : JSON.createObjectNode();
        applyDefaults(copy, inputSchemaNode);
        return copy;
    }

    private static void applyDefaults(ObjectNode data, JsonNode schemaNode) {
        JsonNode props = schemaNode.path("properties");
        Iterator<Map.Entry<String, JsonNode>> it = props.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> p = it.next();
            JsonNode propSchema = p.getValue();
            if (!data.has(p.getKey()) && propSchema.has("default")) {
                data.set(p.getKey(), propSchema.get("default"));
            }
            if ("object".equals(propSchema.path("type").asText(null)) && propSchema.has("properties")) {
                if (!data.has(p.getKey())) {
                    data.set(p.getKey(), JSON.createObjectNode());
                }
                JsonNode child = data.get(p.getKey());
                if (child.isObject()) {
                    applyDefaults((ObjectNode) child, propSchema);
                }
            }
        }
    }

    static String stripFence(String text) {
        String t = text.strip();
        Matcher m = FENCE.matcher(t);
        if (m.find()) {
            return m.group(1).strip();
        }
        if (t.startsWith("{")) {
            return t;
        }
        // Models often narrate before the JSON after a tool loop ("All evidence collected. ..."): start at the first
        // '{' from which valid JSON follows, so braces inside the narration ("{see below}") are skipped.
        for (int start = t.indexOf('{'); start >= 0; start = t.indexOf('{', start + 1)) {
            String candidate = t.substring(start);
            try {
                JSON.readTree(candidate);
                return candidate;
            } catch (Exception ignored) {
                // not the start of the JSON answer, try the next '{'
            }
        }
        return t;
    }

    private static List<String> errors(JsonSchema schema, JsonNode node) {
        return schema.validate(node).stream().map(ValidationMessage::getMessage).sorted().toList();
    }
}
