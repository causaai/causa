package com.causa.app.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.mcp.ToolCallRecord;
import com.causa.app.spec.AgentSpec;
import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ValidationEngineTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String RULES = """
            id: greeting
            rules:
              - id: used-tool
                kind: required
                weight: 3
                signal: { tool: "hello.say_hello", regex: "${input.name}" }
              - id: mentions-name
                kind: required
                weight: 3
                output: { path: /greeting, regex: "(?i)${input.name}" }
              - id: short
                output: { path: /greeting, max_length: 30 }
              - id: nothing-written
                kind: exclusion
                signal: { tool: "hello.*_greeting", outcome: executed }
            """;

    private static JsonNode json(String s) {
        try {
            return JSON.readTree(s);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static ToolCallRecord call(String tool, String outcome, String result) {
        return new ToolCallRecord("id", "hello", tool, "{}", outcome, null, result, false);
    }

    private static ValidationEngine engine(String rules, AgentSpec.Validation settings) {
        return ValidationEngine.create(settings, List.of(Ruleset.parse("r.yml", rules)));
    }

    private static ValidationResult run(ValidationEngine e, String output, ToolCallRecord... trace) {
        return e.validate(json(output), json("{\"name\":\"Ada\"}"), List.of(trace));
    }

    private static final ToolCallRecord HELLO = call("say_hello", "executed", "Hello, Ada! Nice to meet you.");

    @Test
    void everyRulePassingIsVerified() {
        ValidationResult r = run(engine(RULES, null), "{\"greeting\":\"Hello, Ada!\"}", HELLO);
        assertEquals(Verdict.VERIFIED, r.verdict());
        assertEquals(1.0, r.score());
        assertEquals("proceed", r.action());
        assertEquals(4, r.rules().size());
        assertEquals("passed", r.rules().get(3).status(), "exclusion rule that did not match passes");
    }

    @Test
    void requiredSignalNeverFetchedIsInconclusiveNotAFailure() {
        ValidationResult r = run(engine(RULES, null), "{\"greeting\":\"Hello, Ada!\"}");
        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
        assertEquals("no_evidence", r.rules().get(0).status());
        assertEquals("draft", r.action());
        assertTrue(r.problems().stream().anyMatch(p -> p.contains("used-tool") && p.contains("no_evidence")));
    }

    @Test
    void blockedCallDoesNotCountAsEvidence() {
        ValidationResult r = run(engine(RULES, null), "{\"greeting\":\"Hello, Ada!\"}",
                call("say_hello", "blocked", null));
        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
    }

    @Test
    void evidenceThatDisagreesIsUnsupported() {
        // the tool greeted someone else
        ValidationResult r = run(engine(RULES, null), "{\"greeting\":\"Hello, Ada!\"}",
                call("say_hello", "executed", "Hello, Bob!"));
        assertEquals(Verdict.UNSUPPORTED, r.verdict());
        assertEquals("failed", r.rules().get(0).status());
        assertEquals("block", r.action());
    }

    @Test
    void failedOutputRuleIsUnsupported() {
        ValidationResult r = run(engine(RULES, null), "{\"greeting\":\"Hello, Bob!\"}", HELLO);
        assertEquals(Verdict.UNSUPPORTED, r.verdict());
        assertEquals("failed", r.rules().get(1).status());
    }

    @Test
    void matchedExclusionRuleIsContradictedAndBeatsEverythingElse() {
        ValidationResult r = run(engine(RULES, null), "{\"greeting\":\"Hello, Ada!\"}", HELLO,
                call("delete_greeting", "executed", "deleted"));
        assertEquals(Verdict.CONTRADICTED, r.verdict());
        assertEquals("violated", r.rules().get(3).status());
        assertEquals("block", r.action());
    }

    @Test
    void failureOutranksMissingEvidence() {
        // one required rule has no evidence, another fails: UNSUPPORTED wins over INCONCLUSIVE
        ValidationResult r = run(engine(RULES, null), "{\"greeting\":\"Hello, Bob!\"}");
        assertEquals(Verdict.UNSUPPORTED, r.verdict());
    }

    @Test
    void supportingRulesDriveTheScoreAgainstThresholds() {
        String rules = """
                rules:
                  - { id: a, output: { path: /v, equals: "1" }, weight: 6 }
                  - { id: b, output: { path: /w, equals: "1" }, weight: 2 }
                  - { id: c, output: { path: /x, equals: "1" }, weight: 2 }
                """;
        ValidationEngine e = engine(rules, null); // supported 0.7, partial 0.4
        JsonNode in = json("{}");

        ValidationResult verified = e.validate(json("{\"v\":\"1\",\"w\":\"1\",\"x\":\"0\"}"), in, List.of());
        assertEquals(Verdict.VERIFIED, verified.verdict());
        assertEquals(0.8, verified.score());

        ValidationResult partial = e.validate(json("{\"v\":\"0\",\"w\":\"1\",\"x\":\"1\"}"), in, List.of());
        assertEquals(Verdict.PARTIAL, partial.verdict());
        assertEquals(0.4, partial.score());
        assertEquals("draft", partial.action());

        ValidationResult unsupported = e.validate(json("{\"v\":\"0\",\"w\":\"1\",\"x\":\"0\"}"), in, List.of());
        assertEquals(Verdict.UNSUPPORTED, unsupported.verdict());
        assertEquals(0.2, unsupported.score());
    }

    @Test
    void thresholdsAndGateAreConfigurable() {
        var settings = new AgentSpec.Validation(Map.of(), "RULE_BASED_PRIORITY",
                new AgentSpec.Thresholds(0.9, 0.1), Map.of("on_partial", "proceed", "on_unsupported", "draft_pr",
                        "on_contradicted", "block_pr"));
        String rules = """
                rules:
                  - { id: a, output: { path: /v, equals: "1" }, weight: 4 }
                  - { id: b, output: { path: /w, equals: "1" } }
                """;
        ValidationEngine e = engine(rules, settings);
        ValidationResult r = e.validate(json("{\"v\":\"1\",\"w\":\"0\"}"), json("{}"), List.of());
        assertEquals(Verdict.PARTIAL, r.verdict(), "0.8 is below the 0.9 threshold");
        assertEquals("proceed", r.action());
        ValidationResult none = e.validate(json("{\"v\":\"0\",\"w\":\"0\"}"), json("{}"), List.of());
        assertEquals(Verdict.UNSUPPORTED, none.verdict());
        assertEquals("draft", none.action(), "the template's *_pr aliases are accepted");
    }

    @Test
    void outputChecksCoverEveryOperator() {
        String rules = """
                rules:
                  - { id: eq,   output: { path: /a, equals: "x" } }
                  - { id: has,  output: { path: /a, contains: "x" } }
                  - { id: one,  output: { path: /a, one_of: ["x", "y"] } }
                  - { id: min,  output: { path: /a, min_length: 1 } }
                  - { id: num,  output: { path: /n, equals: "5" } }
                  - { id: deep, output: { path: /o/p, equals: "q" } }
                """;
        ValidationResult r = engine(rules, null).validate(json("{\"a\":\"x\",\"n\":5,\"o\":{\"p\":\"q\"}}"), json("{}"), List.of());
        assertEquals(Verdict.VERIFIED, r.verdict(), r.problems().toString());
        ValidationResult missing = engine(rules, null).validate(json("{}"), json("{}"), List.of());
        assertEquals("failed", missing.rules().get(0).status(), "a missing output value is a failure");
    }

    @Test
    void invalidSettingsAreRejectedWhenBuilt() {
        Ruleset rs = Ruleset.parse("r.yml", RULES);
        assertThrows(SpecException.class, () -> ValidationEngine.create(
                new AgentSpec.Validation(Map.of(), "MAJORITY", null, null), List.of(rs)));
        assertThrows(SpecException.class, () -> ValidationEngine.create(
                new AgentSpec.Validation(Map.of(), null, new AgentSpec.Thresholds(0.3, 0.6), null), List.of(rs)));
        assertThrows(SpecException.class, () -> ValidationEngine.create(
                new AgentSpec.Validation(Map.of(), null, null, Map.of("on_bogus", "block")), List.of(rs)));
        assertThrows(SpecException.class, () -> ValidationEngine.create(
                new AgentSpec.Validation(Map.of(), null, null, Map.of("on_partial", "explode")), List.of(rs)));
    }
}
