package com.causa.app.agent;

import com.causa.app.llm.ChatModelFactory;
import com.causa.app.llm.LlmConfig;
import com.causa.app.mcp.McpConfig;
import com.causa.app.mcp.McpConnector;
import com.causa.app.mcp.ToolPolicy;
import com.causa.app.prompt.PromptRenderer;
import com.causa.app.validation.Ruleset;
import com.causa.app.validation.ValidationEngine;
import com.causa.app.spec.AgentSpec;
import com.causa.app.spec.DirectorySpecSource;
import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import dev.langchain4j.model.chat.ChatModel;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic builder: agent folder -> validated, wired AgentInstance. It uses no LLM.
 * Any problem is a SpecException so a bad agent is rejected before it can serve a request.
 */
@ApplicationScoped
public class AgentBuilder {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final JsonSchemaFactory SCHEMAS = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    @Inject
    LlmConfig llmConfig;

    @Inject
    ChatModelFactory chatModels;

    @Inject
    McpConfig mcpConfig;

    @Inject
    McpConnector mcpConnector;

    public AgentInstance build(DirectorySpecSource.Loaded loaded) {
        AgentSpec spec = loaded.spec();
        Path dir = loaded.dir();
        String label = dir.getFileName().toString();

        require(spec.id() != null && !spec.id().isBlank(), label, "id is required");
        require(spec.id().matches("[a-z][a-z0-9-]*"), label, "id must match [a-z][a-z0-9-]*");
        require(spec.version() != null, label, "version is required");
        require(spec.llm() != null && spec.llm().provider() != null && spec.llm().model() != null, label,
                "llm.provider and llm.model are required");
        require(spec.prompts() != null && spec.prompts().containsKey("system") && spec.prompts().containsKey("task"),
                label, "prompts.system and prompts.task are required");
        require(spec.input() != null && spec.input().schema() != null, label, "input.schema is required");
        require(spec.output() != null && spec.output().schema() != null, label, "output.schema is required");

        String system = PromptRenderer.stripFrontmatter(read(dir, spec.prompts().get("system")));
        String task = PromptRenderer.stripFrontmatter(read(dir, spec.prompts().get("task")));

        StringBuilder skills = new StringBuilder();
        List<String> skillNames = spec.skills() == null ? List.of() : spec.skills();
        for (String skill : skillNames) {
            String body = PromptRenderer.stripFrontmatter(read(dir, "skills/" + skill + "/SKILL.md"));
            skills.append("\n\n# Skill: ").append(skill).append('\n').append(body);
        }

        JsonNode inputNode = readJson(dir, spec.input().schema());
        JsonNode outputNode = readJson(dir, spec.output().schema());
        JsonSchema inputSchema = schema(inputNode, spec.input().schema());
        JsonSchema outputSchema = schema(outputNode, spec.output().schema());

        Set<String> known = new java.util.HashSet<>();
        inputNode.path("properties").fieldNames().forEachRemaining(known::add);
        List<String> unknown = new ArrayList<>(PromptRenderer.variables(task));
        unknown.removeIf(known::contains);
        require(unknown.isEmpty(), label, "prompt variables not declared in the input schema: " + unknown);

        String providerName = spec.llm().provider();
        LlmConfig.Provider provider = llmConfig.providers().get(providerName);
        require(provider != null, label, "llm.provider '" + providerName
                + "' is not configured (causa.llm.providers." + providerName + ".* in application.properties)");
        ChatModel model = chatModels.create(providerName, provider, spec.llm(),
                spec.limits() == null ? null : spec.limits().maxTokens());

        List<String> servers = spec.mcp() == null || spec.mcp().servers() == null ? List.of() : spec.mcp().servers();
        for (String server : servers) {
            require(mcpConfig.servers().containsKey(server), label, "mcp server '" + server
                    + "' is not configured (mcpServers." + server + " in mcp.json)");
        }
        List<String> allow = spec.mcp() == null ? List.of() : spec.mcp().allowTools();
        List<String> deny = spec.mcp() == null ? List.of() : spec.mcp().denyTools();
        require(servers.isEmpty() || (allow != null && !allow.isEmpty()), label,
                "mcp.servers is set but mcp.allow_tools is empty; tools are denied by default");
        AgentSpec.Limits limits = spec.limits();
        int maxCalls = limits == null || limits.maxToolCalls() == null ? 0 : limits.maxToolCalls();
        int maxBytes = limits == null || limits.maxResultBytes() == null ? 20000 : limits.maxResultBytes();
        int maxIter = spec.llm().maxToolIterations() == null ? 5 : spec.llm().maxToolIterations();

        ValidationEngine validation = validation(spec, dir, label, known);
        if (validation != null) {
            validation.setLlmJudge(prompt -> {
                dev.langchain4j.model.chat.request.ChatRequest req = dev.langchain4j.model.chat.request.ChatRequest.builder()
                        .messages(List.of(dev.langchain4j.data.message.UserMessage.from(prompt)))
                        .build();
                return model.chat(req).aiMessage().text();
            });
        }

        return new AgentInstance(spec, model, system + skills, task, inputNode, inputSchema, outputSchema,
                mcpConnector, servers, new ToolPolicy(allow, deny), maxCalls, maxBytes, maxIter, validation);
    }

    /** Loads validation.rulesets; null when the agent defines none. Any problem fails the build. */
    private static ValidationEngine validation(AgentSpec spec, Path dir, String label, Set<String> inputProperties) {
        AgentSpec.Validation v = spec.validation();
        if (v == null || v.rulesets() == null || v.rulesets().isEmpty()) {
            return null;
        }
        Map<String, Ruleset> rulesetMap = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, String> entry : v.rulesets().entrySet()) {
            String key = entry.getKey();
            String file = entry.getValue();
            Ruleset ruleset = Ruleset.parse(file, read(dir, file));
            List<String> undeclared = new ArrayList<>(ruleset.variables());
            undeclared.removeIf(inputProperties::contains);
            require(undeclared.isEmpty(), label, "ruleset " + file + " uses ${input.*} variables not declared in the input schema: "
                    + undeclared);
            rulesetMap.put(key, ruleset);
        }
        if (v.select() != null) {
            AgentSpec.Select sel = v.select();
            require(sel.by() != null && JSON_POINTER.matcher(sel.by()).matches(), label,
                    "validation.select.by must be a valid JSON Pointer starting with '/' (e.g. /change_kind); "
                            + "'~' must be escaped as '~0' or '~1'");
            require(sel.mappings() != null && !sel.mappings().isEmpty(), label,
                    "validation.select must define at least one mapping");
            for (Map.Entry<String, List<String>> entry : sel.mappings().entrySet()) {
                require(entry.getValue() != null && !entry.getValue().isEmpty(), label,
                        "validation.select mapping '" + entry.getKey() + "' must select at least one ruleset");
                for (String ref : entry.getValue()) {
                    boolean exists = rulesetMap.containsKey(ref)
                            || rulesetMap.values().stream().anyMatch(r -> r.id().equalsIgnoreCase(ref));
                    require(exists, label, "validation.select references unknown ruleset '" + ref + "'");
                }
            }
        }
        return ValidationEngine.create(v, rulesetMap);
    }

    /** RFC 6901 non-empty JSON Pointer: each reference token may only contain '~' as '~0' or '~1'. */
    private static final java.util.regex.Pattern JSON_POINTER = java.util.regex.Pattern.compile("(?:/(?:[^/~]|~[01])*)+");

    private static void require(boolean ok, String label, String message) {
        if (!ok) {
            throw new SpecException("Agent '" + label + "': " + message);
        }
    }

    private static String read(Path dir, String relative) {
        Path f = dir.resolve(relative).normalize();
        if (!f.startsWith(dir.normalize())) {
            throw new SpecException("Path escapes the agent folder: " + relative);
        }
        try {
            return Files.readString(f);
        } catch (IOException e) {
            throw new SpecException("Cannot read " + f + ": " + e.getMessage(), e);
        }
    }

    private static JsonNode readJson(Path dir, String relative) {
        try {
            return JSON.readTree(read(dir, relative));
        } catch (IOException e) {
            throw new SpecException("Invalid JSON in " + relative + ": " + e.getMessage(), e);
        }
    }

    private static JsonSchema schema(JsonNode node, String name) {
        try {
            return SCHEMAS.getSchema(node);
        } catch (RuntimeException e) {
            throw new SpecException("Invalid JSON Schema " + name + ": " + e.getMessage(), e);
        }
    }
}
