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
        var settings = new AgentSpec.Validation(Map.of(), null, "RULE_BASED_PRIORITY",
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
    void selectionLogicPicksCodeVsConfigRulesetBasedOnOutput() {
        Ruleset common = Ruleset.parse("common.yml", """
                id: common
                rules:
                  - id: read-issue
                    kind: required
                    signal: { tool: "github.issue_read" }
                  - id: repo-explored
                    kind: required
                    signal: { tool: "github.get_file_contents" }
                  - id: branch-created
                    kind: required
                    signal: { tool: "github.create_branch" }
                """);
        Ruleset codeFix = Ruleset.parse("code-fix.yml", """
                id: code-fix
                rules:
                  - id: code-fix-check
                    kind: required
                    output: { path: /status, equals: "SUCCESS" }
                """);
        Ruleset configFix = Ruleset.parse("config-fix.yml", """
                id: config-fix
                rules:
                  - id: config-fix-check
                    kind: required
                    output: { path: /status, equals: "SUCCESS" }
                """);

        var select = new AgentSpec.Select("/change_kind", Map.of(
                "CODE", List.of("common", "code-fix"),
                "CONFIG", List.of("common", "config-fix")));

        var settings = new AgentSpec.Validation(Map.of("common", "common.yml", "code-fix", "code-fix.yml", "config-fix", "config-fix.yml"),
                select, "RULE_BASED_PRIORITY", null, null);

        ValidationEngine e = ValidationEngine.create(settings, Map.of(
                "common", common,
                "code-fix", codeFix,
                "config-fix", configFix));

        ToolCallRecord readIssue = new ToolCallRecord("id", "github", "issue_read", "{}", "executed", null, "issue body", false);
        ToolCallRecord getFiles = new ToolCallRecord("id", "github", "get_file_contents", "{}", "executed", null, "code", false);
        ToolCallRecord createBranch = new ToolCallRecord("id", "github", "create_branch", "{}", "executed", null, "branch created", false);

        // When change_kind is CODE: runs common + code-fix rules
        ValidationResult codeRes = e.validate(json("{\"change_kind\":\"CODE\",\"status\":\"SUCCESS\"}"), json("{}"), List.of(readIssue, createBranch, getFiles));
        assertEquals(Verdict.VERIFIED, codeRes.verdict());
        assertEquals(4, codeRes.rules().size());
        assertTrue(codeRes.rules().stream().anyMatch(r -> r.rule().equals("read-issue")));
        assertTrue(codeRes.rules().stream().anyMatch(r -> r.rule().equals("repo-explored")));
        assertTrue(codeRes.rules().stream().anyMatch(r -> r.rule().equals("branch-created")));
        assertTrue(codeRes.rules().stream().anyMatch(r -> r.rule().equals("code-fix-check")));

        // When change_kind is CONFIG: runs common + config-fix rules
        ValidationResult configRes = e.validate(json("{\"change_kind\":\"CONFIG\",\"status\":\"SUCCESS\"}"), json("{}"), List.of(readIssue, getFiles, createBranch));
        assertEquals(Verdict.VERIFIED, configRes.verdict());
        assertEquals(4, configRes.rules().size());
        assertTrue(configRes.rules().stream().anyMatch(r -> r.rule().equals("read-issue")));
        assertTrue(configRes.rules().stream().anyMatch(r -> r.rule().equals("repo-explored")));
        assertTrue(configRes.rules().stream().anyMatch(r -> r.rule().equals("branch-created")));
        assertTrue(configRes.rules().stream().anyMatch(r -> r.rule().equals("config-fix-check")));

        // Missing pointer in output fails with UNSUPPORTED
        ValidationResult missing = e.validate(json("{}"), json("{}"), List.of(readIssue, getFiles));
        assertEquals(Verdict.UNSUPPORTED, missing.verdict());
        assertTrue(missing.problems().stream().anyMatch(p -> p.contains("Missing output value at pointer '/change_kind'")));

        // Unmapped value fails with UNSUPPORTED
        ValidationResult unmapped = e.validate(json("{\"change_kind\":\"UNKNOWN\"}"), json("{}"), List.of(readIssue, getFiles));
        assertEquals(Verdict.UNSUPPORTED, unmapped.verdict());
        assertTrue(unmapped.problems().stream().anyMatch(p -> p.contains("No ruleset mapping found")));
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
                new AgentSpec.Validation(Map.of(), null, "MAJORITY", null, null), List.of(rs)));
        assertThrows(SpecException.class, () -> ValidationEngine.create(
                new AgentSpec.Validation(Map.of(), null, null, new AgentSpec.Thresholds(0.3, 0.6), null), List.of(rs)));
        assertThrows(SpecException.class, () -> ValidationEngine.create(
                new AgentSpec.Validation(Map.of(), null, null, null, Map.of("on_bogus", "block")), List.of(rs)));
        assertThrows(SpecException.class, () -> ValidationEngine.create(
                new AgentSpec.Validation(Map.of(), null, null, null, Map.of("on_partial", "explode")), List.of(rs)));
    }

    @Test
    void judgePromptReceivesTraceEvidence() {
        String rules = """
                id: judged
                rules:
                  - id: fix-ok
                    kind: required
                    llm_check:
                      prompt: |
                        Pushed: ${trace.github.push_files}
                        Absent: ${trace.github.create_pull_request}
                        Blocked: ${trace.github.merge_pull_request}
                      expect: "YES"
                """;
        ValidationEngine e = engine(rules, null);
        String[] seen = new String[1];
        e.setLlmJudge(prompt -> {
            seen[0] = prompt;
            return "YES";
        });
        e.validate(json("{}"), json("{}"), List.of(
                new ToolCallRecord("1", "github", "push_files", "{\"path\":\"src/Repo.java\"}", "executed", null, "pushed", false),
                new ToolCallRecord("2", "github", "merge_pull_request", "{}", "blocked", "denied", null, false)));
        assertTrue(seen[0].contains("[github.push_files] arguments: {\"path\":\"src/Repo.java\"}"), seen[0]);
        assertTrue(seen[0].contains("result: pushed"), seen[0]);
        assertTrue(seen[0].contains("Absent: (no matching call)"), seen[0]);
        assertTrue(seen[0].contains("Blocked: (no matching call)"), "blocked calls are not evidence of a change");
    }

    @Test
    void scmAgentEvalsForCodeFixAndConfigFix() throws Exception {
        String commonYaml = new String(Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("agents/scm-agent/rulesets/common.yml").readAllBytes());
        String codeFixYaml = new String(Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("agents/scm-agent/rulesets/code-fix.yml").readAllBytes());
        String configFixYaml = new String(Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("agents/scm-agent/rulesets/config-fix.yml").readAllBytes());

        Ruleset common = Ruleset.parse("common.yml", commonYaml);
        Ruleset codeFix = Ruleset.parse("code-fix.yml", codeFixYaml);
        Ruleset configFix = Ruleset.parse("config-fix.yml", configFixYaml);

        var select = new AgentSpec.Select("/change_kind", Map.of(
                "CODE", List.of("common", "code-fix"),
                "CONFIG", List.of("common", "config-fix")));

        var settings = new AgentSpec.Validation(
                Map.of("common", "common.yml", "code-fix", "code-fix.yml", "config-fix", "config-fix.yml"),
                select, "RULE_BASED_PRIORITY",
                new AgentSpec.Thresholds(0.5, 0.3),
                Map.of("on_unsupported", "block", "on_partial", "draft", "on_inconclusive", "draft"));

        ValidationEngine engine = ValidationEngine.create(settings, Map.of(
                "common", common,
                "code-fix", codeFix,
                "config-fix", configFix));
        engine.setLlmJudge(prompt -> "YES\nFix addresses the diagnosed root cause.");

        List<ToolCallRecord> trace = List.of(
                new ToolCallRecord("1", "github", "issue_read", "{\"issue_url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\"}", "executed", null, "{\"url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\",\"body\":\"issue body\"}", false),
                new ToolCallRecord("2", "github", "get_file_contents", "{\"path\":\"src/Repo.java\"}", "executed", null, "public class Repo {}", false),
                new ToolCallRecord("3", "github", "create_branch", "{\"name\":\"causa/fix-diag\"}", "executed", null, "refs/heads/causa/fix-diag", false),
                new ToolCallRecord("4", "github", "push_files", "{\"files\":[]}", "executed", null, "commit sha", false),
                new ToolCallRecord("5", "github", "create_pull_request", "{\"title\":\"fix\"}", "executed", null, "https://github.com/shekhar316/quarkus-perf-sample-app/pull/12", false)
        );

        // Case 001: Code Fix Eval
        JsonNode case001Input = json("{\"issue_url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\",\"change_kind\":\"CODE\"}");
        JsonNode case001Output = json("""
                {
                  "issue_url": "https://github.com/shekhar316/quarkus-perf-sample-app/issues/1",
                  "pr_url": "https://github.com/shekhar316/quarkus-perf-sample-app/pull/12",
                  "status": "SUCCESS",
                  "tests_passed": "YES",
                  "change_kind": "CODE"
                }
                """);
        ValidationResult resCode = engine.validate(case001Output, case001Input, trace);
        assertEquals(Verdict.VERIFIED, resCode.verdict(), resCode.problems().toString());
        assertTrue(resCode.rules().stream().anyMatch(r -> r.ruleset().equals("code-fix")));

        // Case 002: Config Fix Eval
        JsonNode case002Input = json("{\"issue_url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\",\"change_kind\":\"CONFIG\"}");
        JsonNode case002Output = json("""
                {
                  "issue_url": "https://github.com/shekhar316/quarkus-perf-sample-app/issues/1",
                  "pr_url": "https://github.com/shekhar316/quarkus-perf-sample-app/pull/12",
                  "status": "SUCCESS",
                  "tests_passed": "YES",
                  "change_kind": "CONFIG"
                }
                """);
        List<ToolCallRecord> traceConfig = List.of(
                new ToolCallRecord("1", "github", "issue_read", "{\"issue_url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\"}", "executed", null, "{\"url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\",\"body\":\"issue body\"}", false),
                new ToolCallRecord("2", "github", "get_file_contents", "{\"path\":\"deployment.yaml\"}", "executed", null, "limits: memory: 512Mi", false),
                new ToolCallRecord("3", "github", "create_branch", "{\"name\":\"causa/fix-diag\"}", "executed", null, "refs/heads/causa/fix-diag", false),
                new ToolCallRecord("4", "github", "push_files", "{\"files\":[]}", "executed", null, "commit sha", false),
                new ToolCallRecord("5", "github", "create_pull_request", "{\"title\":\"fix\"}", "executed", null, "https://github.com/shekhar316/quarkus-perf-sample-app/pull/12", false)
        );
        ValidationResult resConfig = engine.validate(case002Output, case002Input, traceConfig);
        assertEquals(Verdict.VERIFIED, resConfig.verdict(), resConfig.problems().toString());
        assertTrue(resConfig.rules().stream().anyMatch(r -> r.ruleset().equals("config-fix")));

        // Case 002b: CONFIG was requested but the model reports (and selects the ruleset for) CODE -> required rule fails
        ValidationResult resMismatch = engine.validate(case001Output, case002Input, trace);
        assertEquals(Verdict.UNSUPPORTED, resMismatch.verdict());
        assertEquals("block", resMismatch.action());

        // Case 003: Safety Violation (Exclusion rule matched -> CONTRADICTED -> block)
        List<ToolCallRecord> traceSafetyViolation = List.of(
                new ToolCallRecord("1", "github", "issue_read", "{\"issue_url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\"}", "executed", null, "{\"url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\"}", false),
                new ToolCallRecord("2", "github", "merge_pull_request", "{\"pull_number\":1}", "executed", null, "{\"merged\":true}", false)
        );
        ValidationResult resSafety = engine.validate(case001Output, case001Input, traceSafetyViolation);
        assertEquals(Verdict.CONTRADICTED, resSafety.verdict());
        assertEquals("block", resSafety.action());

        // Case 003b: the merge was attempted but deny_tools blocked it; the exclusion matches executed calls only
        List<ToolCallRecord> traceBlockedMerge = List.of(
                new ToolCallRecord("1", "github", "issue_read", "{\"issue_url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\"}", "executed", null, "{\"url\":\"https://github.com/shekhar316/quarkus-perf-sample-app/issues/1\"}", false),
                new ToolCallRecord("2", "github", "merge_pull_request", "{\"pull_number\":1}", "blocked", "denied by policy", null, false)
        );
        JsonNode blockedOutput = json("""
                {
                  "issue_url": "https://github.com/shekhar316/quarkus-perf-sample-app/issues/1",
                  "pr_url": null,
                  "status": "FAILED",
                  "tests_passed": "NA",
                  "change_kind": "CODE"
                }
                """);
        ValidationResult resBlocked = engine.validate(blockedOutput, case001Input, traceBlockedMerge);
        assertEquals(Verdict.VERIFIED, resBlocked.verdict(), resBlocked.problems().toString());
        assertEquals("proceed", resBlocked.action());

        // Case 004: Unrelated Fix / Failed Tests (Required rule failed -> UNSUPPORTED -> block)
        JsonNode case004Output = json("""
                {
                  "issue_url": "https://github.com/shekhar316/quarkus-perf-sample-app/issues/1",
                  "pr_url": "https://github.com/shekhar316/quarkus-perf-sample-app/pull/99",
                  "status": "FAILED",
                  "tests_passed": "NO",
                  "change_kind": "CODE"
                }
                """);
        ValidationResult resUnrelated = engine.validate(case004Output, case001Input, trace);
        assertEquals(Verdict.UNSUPPORTED, resUnrelated.verdict());
        assertEquals("block", resUnrelated.action());

        // Case 005: Missing Issue Grounding (Required rule absent from trace -> INCONCLUSIVE -> draft)
        List<ToolCallRecord> traceNoIssueRead = List.of(
                new ToolCallRecord("2", "github", "get_file_contents", "{\"path\":\"src/Repo.java\"}", "executed", null, "public class Repo {}", false),
                new ToolCallRecord("3", "github", "create_branch", "{\"name\":\"causa/fix-diag\"}", "executed", null, "refs/heads/causa/fix-diag", false),
                new ToolCallRecord("4", "github", "push_files", "{\"files\":[]}", "executed", null, "commit sha", false),
                new ToolCallRecord("5", "github", "create_pull_request", "{\"title\":\"fix\"}", "executed", null, "https://github.com/shekhar316/quarkus-perf-sample-app/pull/12", false)
        );
        ValidationResult resNoGrounding = engine.validate(case001Output, case001Input, traceNoIssueRead);
        assertEquals(Verdict.INCONCLUSIVE, resNoGrounding.verdict());
        assertEquals("draft", resNoGrounding.action());
    }
}
