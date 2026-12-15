package com.causa.app.validation;

import com.causa.app.mcp.ToolCallRecord;
import com.causa.app.mcp.ToolPolicy;
import com.causa.app.spec.AgentSpec;
import com.causa.app.spec.SpecException;
import com.causa.app.validation.ValidationResult.RuleResult;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs an agent's rulesets over one answer and its tool-call trace, and turns the result into a verdict.
 * Deterministic and LLM-free. Aggregation is RULE_BASED_PRIORITY, evaluated in this order:
 * <ol>
 *   <li>an exclusion rule matched                      -> CONTRADICTED</li>
 *   <li>a required rule failed (evidence disagrees)    -> UNSUPPORTED</li>
 *   <li>a required rule has no evidence in the trace   -> INCONCLUSIVE (absence of evidence is not contradiction)</li>
 *   <li>otherwise the weighted score of required + supporting rules: &gt;= thresholds.supported -> VERIFIED,
 *       &gt;= thresholds.partial -> PARTIAL, below -> UNSUPPORTED</li>
 * </ol>
 * The gate then maps the verdict to an action: "proceed", "draft" or "block".
 */
public final class ValidationEngine {

    static final double DEFAULT_SUPPORTED = 0.7;
    static final double DEFAULT_PARTIAL = 0.4;

    /** Gate values: the platform's own words, plus the Causa template's *_pr aliases. */
    private static final Map<String, String> ACTIONS = Map.of(
            "block", "block", "block_pr", "block",
            "draft", "draft", "draft_pr", "draft",
            "proceed", "proceed", "open_pr", "proceed");

    private static final Map<String, Verdict> GATE_KEYS = Map.of(
            "on_verified", Verdict.VERIFIED,
            "on_partial", Verdict.PARTIAL,
            "on_unsupported", Verdict.UNSUPPORTED,
            "on_contradicted", Verdict.CONTRADICTED,
            "on_inconclusive", Verdict.INCONCLUSIVE);

    private final Map<String, Ruleset> rulesets;
    private final AgentSpec.Select select;
    private final double supported;
    private final double partial;
    private final Map<Verdict, String> gate;
    private volatile LlmJudge llmJudge = LlmJudge.NONE;

    ValidationEngine(Map<String, Ruleset> rulesets, AgentSpec.Select select, double supported, double partial, Map<Verdict, String> gate) {
        this.rulesets = Map.copyOf(rulesets);
        this.select = select;
        this.supported = supported;
        this.partial = partial;
        this.gate = gate;
    }

    public void setLlmJudge(LlmJudge judge) {
        this.llmJudge = judge == null ? LlmJudge.NONE : judge;
    }

    /** Builds an engine from the agent's validation: block. Throws SpecException for anything unsupported. */
    public static ValidationEngine create(AgentSpec.Validation v, List<Ruleset> rulesets) {
        Map<String, Ruleset> map = new java.util.LinkedHashMap<>();
        for (Ruleset r : rulesets) {
            if (map.put(r.id(), r) != null) {
                throw new SpecException("Duplicate ruleset id '" + r.id() + "'");
            }
        }
        return create(v, map);
    }

    public static ValidationEngine create(AgentSpec.Validation v, Map<String, Ruleset> rulesets) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Ruleset r : rulesets.values()) {
            if (!ids.add(r.id().toLowerCase(java.util.Locale.ROOT))) {
                throw new SpecException("Duplicate ruleset id '" + r.id() + "'");
            }
        }
        if (v != null && v.aggregation() != null && !v.aggregation().equals("RULE_BASED_PRIORITY")) {
            throw new SpecException("validation.aggregation '" + v.aggregation() + "' is not supported (only RULE_BASED_PRIORITY)");
        }
        double supported = DEFAULT_SUPPORTED;
        double partial = DEFAULT_PARTIAL;
        if (v != null && v.thresholds() != null) {
            supported = v.thresholds().supported() == null ? supported : v.thresholds().supported();
            partial = v.thresholds().partial() == null ? partial : v.thresholds().partial();
        }
        if (partial < 0 || supported > 1 || partial > supported) {
            throw new SpecException("validation.thresholds must satisfy 0 <= partial <= supported <= 1");
        }

        Map<Verdict, String> gate = new EnumMap<>(Verdict.class);
        gate.put(Verdict.VERIFIED, "proceed");
        gate.put(Verdict.PARTIAL, "draft");
        gate.put(Verdict.UNSUPPORTED, "block");
        gate.put(Verdict.CONTRADICTED, "block");
        gate.put(Verdict.INCONCLUSIVE, "draft");
        if (v != null && v.gate() != null) {
            for (Map.Entry<String, String> e : v.gate().entrySet()) {
                Verdict verdict = GATE_KEYS.get(e.getKey());
                if (verdict == null) {
                    throw new SpecException("validation.gate: unknown key '" + e.getKey() + "' (allowed: "
                            + new TreeSet<>(GATE_KEYS.keySet()) + ")");
                }
                String action = ACTIONS.get(e.getValue());
                if (action == null) {
                    throw new SpecException("validation.gate." + e.getKey() + ": unknown value '" + e.getValue()
                            + "' (allowed: " + new TreeSet<>(ACTIONS.keySet()) + ")");
                }
                gate.put(verdict, action);
            }
        }
        return new ValidationEngine(rulesets, v == null ? null : v.select(), supported, partial, gate);
    }

    public List<Ruleset> rulesets() {
        return List.copyOf(rulesets.values());
    }

    public AgentSpec.Select select() {
        return select;
    }

    public ValidationResult validate(JsonNode output, JsonNode input, List<ToolCallRecord> trace) {
        List<Ruleset> activeRulesets;
        if (select != null && select.by() != null) {
            JsonNode selectorNode = output.at(select.by());
            if (selectorNode.isMissingNode() || selectorNode.isNull()) {
                RuleResult err = new RuleResult("select", "select-by", "required", "failed",
                        "Missing output value at pointer '" + select.by() + "' required for ruleset selection");
                return new ValidationResult(Verdict.UNSUPPORTED, 0.0, gate.get(Verdict.UNSUPPORTED), List.of(err));
            }
            String key = selectorNode.isValueNode() ? selectorNode.asText() : selectorNode.toString();
            List<String> matched = select.resolveRulesets(key);
            if (matched.isEmpty()) {
                RuleResult err = new RuleResult("select", "select-mapping", "required", "failed",
                        "No ruleset mapping found for " + select.by() + " = '" + key + "'");
                return new ValidationResult(Verdict.UNSUPPORTED, 0.0, gate.get(Verdict.UNSUPPORTED), List.of(err));
            }
            activeRulesets = new ArrayList<>();
            for (String name : matched) {
                Ruleset r = rulesets.get(name);
                if (r == null) {
                    r = rulesets.values().stream().filter(rs -> rs.id().equalsIgnoreCase(name)).findFirst().orElse(null);
                }
                if (r != null && !activeRulesets.contains(r)) {
                    activeRulesets.add(r);
                }
            }
        } else {
            activeRulesets = List.copyOf(rulesets.values());
        }

        List<RuleResult> results = new ArrayList<>();
        double passedWeight = 0;
        double scoredWeight = 0;
        boolean violated = false;
        boolean requiredFailed = false;
        boolean requiredNoEvidence = false;

        for (Ruleset ruleset : activeRulesets) {
            for (Ruleset.Rule rule : ruleset.rules()) {
                Eval e;
                if (rule.output() != null) {
                    e = checkOutput(rule.output(), output, input);
                } else if (rule.signal() != null) {
                    e = checkSignal(rule.signal(), input, trace);
                } else {
                    e = checkLlm(rule.llmCheck(), output, input, trace);
                }
                String status;
                String detail = e.detail();
                if (rule.kind() == Ruleset.Kind.EXCLUSION) {
                    // an exclusion rule describes something that must NOT happen
                    status = e.status().equals("passed") ? "violated" : "passed";
                    if (status.equals("passed")) {
                        detail = "not present";
                    }
                    violated |= status.equals("violated");
                } else {
                    status = e.status();
                    scoredWeight += rule.weight();
                    if (status.equals("passed")) {
                        passedWeight += rule.weight();
                    } else if (rule.kind() == Ruleset.Kind.REQUIRED) {
                        requiredFailed |= status.equals("failed");
                        requiredNoEvidence |= status.equals("no_evidence");
                    }
                }
                String what = rule.description().isBlank() ? "" : rule.description() + ": ";
                results.add(new RuleResult(ruleset.id(), rule.id(), rule.kind().name().toLowerCase(), status, what + detail));
            }
        }

        double score = scoredWeight == 0 ? 1.0 : passedWeight / scoredWeight;
        Verdict verdict;
        if (violated) {
            verdict = Verdict.CONTRADICTED;
        } else if (requiredFailed) {
            verdict = Verdict.UNSUPPORTED;
        } else if (requiredNoEvidence) {
            verdict = Verdict.INCONCLUSIVE;
        } else if (score >= supported) {
            verdict = Verdict.VERIFIED;
        } else if (score >= partial) {
            verdict = Verdict.PARTIAL;
        } else {
            verdict = Verdict.UNSUPPORTED;
        }
        return new ValidationResult(verdict, Math.round(score * 100.0) / 100.0, gate.get(verdict), List.copyOf(results));
    }

    /** status: "passed", "failed" or "no_evidence". */
    private record Eval(String status, String detail) {
        static Eval passed(String d) {
            return new Eval("passed", d);
        }

        static Eval failed(String d) {
            return new Eval("failed", d);
        }

        static Eval noEvidence(String d) {
            return new Eval("no_evidence", d);
        }
    }

    private static Eval checkOutput(Ruleset.OutputCheck c, JsonNode output, JsonNode input) {
        JsonNode value = output.at(c.path());
        if (value.isMissingNode() || value.isNull()) {
            return Eval.failed("no value at " + c.path());
        }
        String text = value.isValueNode() ? value.asText() : value.toString();
        if (c.equalTo() != null) {
            String expected = Ruleset.substitute(c.equalTo(), input, false);
            if (!text.equals(expected)) {
                return Eval.failed(c.path() + " is not equal to '" + expected + "'");
            }
        }
        if (c.contains() != null) {
            String needle = Ruleset.substitute(c.contains(), input, false);
            if (!text.contains(needle)) {
                return Eval.failed(c.path() + " does not contain '" + needle + "'");
            }
        }
        if (c.regex() != null) {
            String re = Ruleset.substitute(c.regex(), input, true);
            if (!Pattern.compile(re).matcher(text).find()) {
                return Eval.failed(c.path() + " does not match /" + re + "/");
            }
        }
        if (c.oneOf() != null) {
            List<String> allowed = c.oneOf().stream().map(s -> Ruleset.substitute(s, input, false)).toList();
            if (!allowed.contains(text)) {
                return Eval.failed(c.path() + " is '" + text + "', expected one of " + allowed);
            }
        }
        if (c.minLength() != null && text.length() < c.minLength()) {
            return Eval.failed(c.path() + " is " + text.length() + " characters, minimum is " + c.minLength());
        }
        if (c.maxLength() != null && text.length() > c.maxLength()) {
            return Eval.failed(c.path() + " is " + text.length() + " characters, maximum is " + c.maxLength());
        }
        return Eval.passed(c.path() + " ok");
    }

    private static final java.util.regex.Pattern OUTPUT_VAR = java.util.regex.Pattern.compile("\\$\\{output\\.([A-Za-z_][A-Za-z0-9_]*)}");

    static String substituteOutput(String s, JsonNode output) {
        java.util.regex.Matcher m = OUTPUT_VAR.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            JsonNode v = output.path(m.group(1));
            String text = v.isMissingNode() || v.isNull() ? "" : v.isValueNode() ? v.asText() : v.toString();
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(text));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static final Pattern TRACE_VAR = Pattern.compile("\\$\\{trace\\.([A-Za-z0-9_.*?]+)}");
    private static final int TRACE_EVIDENCE_CAP = 6000;

    /**
     * Replaces ${trace.server.tool} (a glob over "server.tool") with the arguments and result of the executed calls
     * to matching tools, so an LLM judge sees real evidence. Each placeholder is capped; "(no matching call)" when none.
     */
    static String substituteTrace(String s, List<ToolCallRecord> trace) {
        Matcher m = TRACE_VAR.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Pattern tool = ToolPolicy.compile(m.group(1));
            String text = trace.stream()
                    .filter(t -> "executed".equals(t.outcome()))
                    .filter(t -> tool.matcher(t.server() + "." + t.tool()).matches())
                    .map(t -> "[" + t.server() + "." + t.tool() + "] arguments: " + t.arguments()
                            + (t.result() == null ? "" : "\nresult: " + t.result()))
                    .collect(java.util.stream.Collectors.joining("\n"));
            if (text.isEmpty()) {
                text = "(no matching call)";
            } else if (text.length() > TRACE_EVIDENCE_CAP) {
                text = text.substring(0, TRACE_EVIDENCE_CAP) + "\n...(truncated)";
            }
            m.appendReplacement(out, Matcher.quoteReplacement(text));
        }
        m.appendTail(out);
        return out.toString();
    }

    private Eval checkLlm(Ruleset.LlmCheck c, JsonNode output, JsonNode input, List<ToolCallRecord> trace) {
        String prompt = Ruleset.substitute(c.prompt(), input, false);
        prompt = substituteOutput(prompt, output);
        prompt = substituteTrace(prompt, trace);
        try {
            String response = llmJudge.evaluate(prompt);
            if (response == null || response.isBlank()) {
                return Eval.noEvidence("LLM judge returned empty response");
            }
            String normalized = response.strip().toUpperCase();
            String expected = c.expect().strip().toUpperCase();
            if (normalized.startsWith(expected)) {
                return Eval.passed("LLM judge: " + response.strip());
            } else {
                return Eval.failed("LLM judge responded '" + response.strip() + "', expected '" + c.expect() + "'");
            }
        } catch (Exception e) {
            return Eval.noEvidence("LLM judge error: " + e.getMessage());
        }
    }

    private static Eval checkSignal(Ruleset.SignalCheck c, JsonNode input, List<ToolCallRecord> trace) {
        Pattern tool = ToolPolicy.compile(c.tool());
        List<ToolCallRecord> matching = trace.stream()
                .filter(t -> tool.matcher(t.server() + "." + t.tool()).matches())
                .filter(t -> c.outcome().equals("any") || c.outcome().equals(t.outcome()))
                .toList();
        String wanted = c.outcome().equals("any") ? "" : c.outcome() + " ";
        if (matching.isEmpty()) {
            return Eval.noEvidence("no " + wanted + "call to " + c.tool() + " in the trace");
        }
        if (c.regex() == null) {
            return Eval.passed(matching.size() + " " + wanted + "call(s) to " + c.tool());
        }
        Pattern re = Pattern.compile(Ruleset.substitute(c.regex(), input, true));
        boolean found = matching.stream().anyMatch(t -> t.result() != null && re.matcher(t.result()).find());
        return found
                ? Eval.passed("result of " + c.tool() + " matches /" + re.pattern() + "/")
                : Eval.failed("no result of " + c.tool() + " matches /" + re.pattern() + "/");
    }
}
