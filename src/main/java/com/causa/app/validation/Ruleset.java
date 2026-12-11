package com.causa.app.validation;

import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A parsed ruleset file (agents/&lt;id&gt;/rulesets/*.yml). A rule checks either the agent's output
 * ({@code output:}) or the tool-call trace ({@code signal:}):
 * <pre>
 * id: greeting-grounding
 * rules:
 *   - id: used-hello-tool
 *     kind: required                  # required | supporting (default) | exclusion
 *     weight: 3                       # default 1; exclusion rules are not scored
 *     signal: { from: trace, tool: "hello.say_hello", outcome: executed, regex: "(?i)${input.name}" }
 *   - id: mentions-name
 *     kind: required
 *     output: { path: /greeting, regex: "(?i)${input.name}" }
 * </pre>
 * Output checks (all given conditions must hold): equals, contains, regex (found anywhere), one_of,
 * min_length, max_length, on the value at the JSON Pointer {@code path}.
 * Signal checks look for a tool call in the trace: {@code tool} is a glob over "server.tool", {@code outcome}
 * is executed (default), blocked, error or any, and the optional {@code regex} must match the tool's result text.
 * {@code ${input.NAME}} is replaced by the agent's input field (quoted when used inside a regex).
 */
public record Ruleset(String file, String id, List<Rule> rules, Set<String> variables) {

    public enum Kind { REQUIRED, SUPPORTING, EXCLUSION }

    public record OutputCheck(String path, String equalTo, String contains, String regex, List<String> oneOf,
                              Integer minLength, Integer maxLength) {}

    public record SignalCheck(String tool, String outcome, String regex) {}

    public record LlmCheck(String prompt, String expect) {}

    public record Rule(String id, Kind kind, int weight, String description, OutputCheck output, SignalCheck signal, LlmCheck llmCheck) {}

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
    private static final Pattern ANY_VAR = Pattern.compile("\\$\\{[^}]*}");
    static final Pattern INPUT_VAR = Pattern.compile("\\$\\{input\\.([A-Za-z_][A-Za-z0-9_]*)}");
    private static final Set<String> OUTCOMES = Set.of("executed", "blocked", "error", "any");

    public static Ruleset parse(String file, String text) {
        JsonNode root;
        try {
            root = YAML.readTree(text);
        } catch (IOException e) {
            throw error(file, "invalid YAML: " + e.getMessage());
        }
        if (root == null || !root.path("rules").isArray() || root.get("rules").isEmpty()) {
            throw error(file, "'rules' must be a non-empty list");
        }
        checkKeys(file, root, Set.of("id", "description", "rules"), "ruleset");
        Set<String> variables = new TreeSet<>();
        Set<String> ids = new HashSet<>();
        List<Rule> rules = new ArrayList<>();
        for (JsonNode node : root.get("rules")) {
            Rule rule = rule(file, node, variables);
            if (!ids.add(rule.id())) {
                throw error(file, "duplicate rule id '" + rule.id() + "'");
            }
            rules.add(rule);
        }
        return new Ruleset(file, root.path("id").asText(file), List.copyOf(rules), Set.copyOf(variables));
    }

    /** Replaces ${input.NAME} with the input field's text; quote=true makes the value literal inside a regex. */
    static String substitute(String s, JsonNode input, boolean quote) {
        Matcher m = INPUT_VAR.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            JsonNode v = input.path(m.group(1));
            String text = v.isMissingNode() || v.isNull() ? "" : v.isValueNode() ? v.asText() : v.toString();
            m.appendReplacement(out, Matcher.quoteReplacement(quote ? Pattern.quote(text) : text));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static Rule rule(String file, JsonNode n, Set<String> variables) {
        if (!n.isObject()) {
            throw error(file, "each rule must be an object");
        }
        checkKeys(file, n, Set.of("id", "kind", "weight", "description", "output", "signal", "llm_check"), "rule");
        String id = n.path("id").asText("");
        if (id.isBlank()) {
            throw error(file, "every rule needs an 'id'");
        }
        String where = "rule '" + id + "'";
        Kind kind;
        try {
            kind = Kind.valueOf(n.path("kind").asText("supporting").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw error(file, where + ": kind must be required, supporting or exclusion");
        }
        int weight = 1;
        if (n.has("weight")) {
            if (!n.get("weight").isInt() || n.get("weight").asInt() < 1) {
                throw error(file, where + ": weight must be an integer >= 1");
            }
            weight = n.get("weight").asInt();
        }
        int checkCount = (n.has("output") ? 1 : 0) + (n.has("signal") ? 1 : 0) + (n.has("llm_check") ? 1 : 0);
        if (checkCount != 1) {
            throw error(file, where + ": needs exactly one of 'output', 'signal' or 'llm_check'");
        }
        return new Rule(id, kind, weight, n.path("description").asText(""),
                n.has("output") ? output(file, where, n.get("output"), variables) : null,
                n.has("signal") ? signal(file, where, n.get("signal"), variables) : null,
                n.has("llm_check") ? llmCheck(file, where, n.get("llm_check"), variables) : null);
    }

    private static OutputCheck output(String file, String where, JsonNode n, Set<String> variables) {
        checkKeys(file, n, Set.of("path", "equals", "contains", "regex", "one_of", "min_length", "max_length"),
                where + ".output");
        String path = n.path("path").asText("");
        if (!path.startsWith("/")) {
            throw error(file, where + ": output.path must be a JSON Pointer such as /greeting");
        }
        List<String> oneOf = null;
        if (n.has("one_of")) {
            if (!n.get("one_of").isArray() || n.get("one_of").isEmpty()) {
                throw error(file, where + ": one_of must be a non-empty list");
            }
            oneOf = new ArrayList<>();
            for (JsonNode v : n.get("one_of")) {
                oneOf.add(track(file, where, v.asText(), variables, false));
            }
        }
        Integer min = lengthBound(file, where, n, "min_length");
        Integer max = lengthBound(file, where, n, "max_length");
        OutputCheck c = new OutputCheck(path,
                n.has("equals") ? track(file, where, n.get("equals").asText(), variables, false) : null,
                n.has("contains") ? track(file, where, n.get("contains").asText(), variables, false) : null,
                n.has("regex") ? track(file, where, n.get("regex").asText(), variables, true) : null,
                oneOf, min, max);
        if (c.equalTo() == null && c.contains() == null && c.regex() == null && c.oneOf() == null && min == null
                && max == null) {
            throw error(file, where + ": output needs at least one of equals, contains, regex, one_of, min_length, max_length");
        }
        return c;
    }

    private static SignalCheck signal(String file, String where, JsonNode n, Set<String> variables) {
        checkKeys(file, n, Set.of("from", "tool", "outcome", "regex"), where + ".signal");
        String from = n.path("from").asText("trace");
        if (!from.equals("trace")) {
            throw error(file, where + ": signal.from '" + from + "' is not supported (only 'trace')");
        }
        String tool = n.path("tool").asText("");
        if (tool.isBlank()) {
            throw error(file, where + ": signal.tool is required (a glob over \"server.tool\")");
        }
        String outcome = n.path("outcome").asText("executed");
        if (!OUTCOMES.contains(outcome)) {
            throw error(file, where + ": signal.outcome must be one of " + new TreeSet<>(OUTCOMES));
        }
        return new SignalCheck(tool, outcome,
                n.has("regex") ? track(file, where, n.get("regex").asText(), variables, true) : null);
    }

    private static LlmCheck llmCheck(String file, String where, JsonNode n, Set<String> variables) {
        checkKeys(file, n, Set.of("prompt", "expect"), where + ".llm_check");
        String prompt = n.path("prompt").asText("");
        if (prompt.isBlank()) {
            throw error(file, where + ": llm_check.prompt is required");
        }
        String expect = n.path("expect").asText("");
        if (expect.isBlank()) {
            throw error(file, where + ": llm_check.expect is required (e.g. 'YES', 'RELEVANT')");
        }
        Matcher any = ANY_VAR.matcher(prompt);
        while (any.find()) {
            Matcher in = INPUT_VAR.matcher(any.group());
            if (in.matches()) {
                variables.add(in.group(1));
            }
        }
        return new LlmCheck(prompt, expect);
    }

    private static Integer lengthBound(String file, String where, JsonNode n, String key) {
        if (!n.has(key)) {
            return null;
        }
        if (!n.get(key).isInt() || n.get(key).asInt() < 0) {
            throw error(file, where + ": " + key + " must be an integer >= 0");
        }
        return n.get(key).asInt();
    }

    /** Records the input fields a string refers to, rejects other placeholders, and checks regexes compile. */
    private static String track(String file, String where, String value, Set<String> variables, boolean regex) {
        Matcher any = ANY_VAR.matcher(value);
        while (any.find()) {
            Matcher in = INPUT_VAR.matcher(any.group());
            if (!in.matches()) {
                throw error(file, where + ": unsupported placeholder " + any.group() + " (only ${input.NAME})");
            }
            variables.add(in.group(1));
        }
        if (regex) {
            try {
                Pattern.compile(INPUT_VAR.matcher(value).replaceAll("x"));
            } catch (PatternSyntaxException e) {
                throw error(file, where + ": invalid regex '" + value + "': " + e.getDescription());
            }
        }
        return value;
    }

    private static void checkKeys(String file, JsonNode n, Set<String> allowed, String what) {
        if (!n.isObject()) {
            throw error(file, what + " must be an object");
        }
        n.fieldNames().forEachRemaining(k -> {
            if (!allowed.contains(k)) {
                throw error(file, "unknown key '" + k + "' in " + what + " (allowed: " + new TreeSet<>(allowed) + ")");
            }
        });
    }

    private static SpecException error(String file, String message) {
        return new SpecException("Ruleset " + file + ": " + message);
    }
}
