package com.causa.app.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.spec.SpecException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class RulesetTest {

    private static final String VALID = """
            id: greeting
            rules:
              - id: used-tool
                kind: required
                weight: 3
                signal: { from: trace, tool: "hello.say_hello", regex: "${input.name}" }
              - id: mentions-name
                output: { path: /greeting, regex: "(?i)${input.name}", max_length: 200 }
              - id: nothing-destructive
                kind: exclusion
                signal: { tool: "hello.delete*", outcome: any }
            """;

    private static SpecException rejected(String yaml) {
        return assertThrows(SpecException.class, () -> Ruleset.parse("r.yml", yaml));
    }

    @Test
    void parsesAValidRuleset() {
        Ruleset r = Ruleset.parse("r.yml", VALID);
        assertEquals("greeting", r.id());
        assertEquals(3, r.rules().size());
        assertEquals(Ruleset.Kind.REQUIRED, r.rules().get(0).kind());
        assertEquals(3, r.rules().get(0).weight());
        assertEquals("executed", r.rules().get(0).signal().outcome(), "outcome defaults to executed");
        assertEquals(Ruleset.Kind.SUPPORTING, r.rules().get(1).kind(), "kind defaults to supporting");
        assertEquals(1, r.rules().get(1).weight());
        assertEquals(Ruleset.Kind.EXCLUSION, r.rules().get(2).kind());
        assertEquals(java.util.Set.of("name"), r.variables());
    }

    @Test
    void rejectsUnknownKeys() {
        assertTrue(rejected("rules:\n  - { id: a, output: { path: /x, equals: y }, severity: high }")
                .getMessage().contains("unknown key 'severity'"));
        assertTrue(rejected("rules:\n  - { id: a, output: { path: /x, equal: y } }")
                .getMessage().contains("unknown key 'equal'"));
        assertTrue(rejected("colour: red\nrules:\n  - { id: a, output: { path: /x, equals: y } }")
                .getMessage().contains("unknown key 'colour'"));
    }

    @Test
    void rejectsStructuralMistakes() {
        assertTrue(rejected("id: x").getMessage().contains("'rules' must be a non-empty list"));
        assertTrue(rejected("rules:\n  - { output: { path: /x, equals: y } }").getMessage().contains("needs an 'id'"));
        assertTrue(rejected("rules:\n  - { id: a }").getMessage().contains("exactly one of 'output' or 'signal'"));
        assertTrue(rejected("rules:\n  - { id: a, output: { path: /x, equals: y }, signal: { tool: t } }")
                .getMessage().contains("exactly one of"));
        assertTrue(rejected("rules:\n  - { id: a, output: { path: /x, equals: y } }\n  - { id: a, signal: { tool: t } }")
                .getMessage().contains("duplicate rule id 'a'"));
        assertTrue(rejected("rules:\n  - { id: a, kind: maybe, signal: { tool: t } }").getMessage().contains("kind must be"));
        assertTrue(rejected("rules:\n  - { id: a, weight: 0, signal: { tool: t } }").getMessage().contains("weight"));
    }

    @Test
    void rejectsBadOutputAndSignalChecks() {
        assertTrue(rejected("rules:\n  - { id: a, output: { path: greeting, equals: y } }")
                .getMessage().contains("JSON Pointer"));
        assertTrue(rejected("rules:\n  - { id: a, output: { path: /x } }").getMessage().contains("at least one of"));
        assertTrue(rejected("rules:\n  - { id: a, output: { path: /x, regex: \"(\" } }").getMessage().contains("invalid regex"));
        assertTrue(rejected("rules:\n  - { id: a, signal: { from: logs, tool: t } }").getMessage().contains("only 'trace'"));
        assertTrue(rejected("rules:\n  - { id: a, signal: { regex: x } }").getMessage().contains("signal.tool is required"));
        assertTrue(rejected("rules:\n  - { id: a, signal: { tool: t, outcome: maybe } }").getMessage().contains("outcome"));
    }

    @Test
    void rejectsUnsupportedPlaceholders() {
        assertTrue(rejected("rules:\n  - { id: a, output: { path: /x, equals: \"${env.HOME}\" } }")
                .getMessage().contains("unsupported placeholder ${env.HOME}"));
    }

    @Test
    void substituteQuotesRegexValues() throws Exception {
        var input = new ObjectMapper().readTree("{\"name\":\"A.da (x)\"}");
        assertEquals("Hi A.da (x)", Ruleset.substitute("Hi ${input.name}", input, false));
        String re = Ruleset.substitute("^${input.name}$", input, true);
        assertTrue(java.util.regex.Pattern.compile(re).matcher("A.da (x)").find());
        assertTrue(!java.util.regex.Pattern.compile(re).matcher("Abda (x)").find(), "'.' must be literal");
    }
}
