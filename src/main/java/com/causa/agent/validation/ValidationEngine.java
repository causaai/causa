package com.causa.agent.validation;

import com.causa.agent.registry.Agent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Validates an agent's own answer, as configured by {@code validation} in its agent.yaml (architecture section 4).
 * One engine per agent. It runs inside the agent, after the agent answers. The orchestrator's validation gate is
 * separate and decides what to do with the verdict.
 * <p>
 * Basic checks only for now:
 * <ul>
 *   <li>{@code rules}: the answer is a non-empty JSON object.</li>
 *   <li>{@code llm}: not implemented. Reported as {@link Verdict#SKIPPED}.</li>
 * </ul>
 * Checking the answer against {@code output.schema} is not implemented yet.
 */
public class ValidationEngine {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final Agent.ValidationConfig config;

    public ValidationEngine(Agent.ValidationConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * @param answer raw text returned by the agent
     */
    public ValidationResult validate(String answer) {
        Map<String, Object> details = new LinkedHashMap<>();

        Verdict rules = Verdict.SKIPPED;
        if (config.rules()) {
            String problem = checkStructure(answer);
            rules = problem == null ? Verdict.VERIFIED : Verdict.REJECTED;
            details.put("rules", problem == null ? "answer is a JSON object" : problem);
        }

        Verdict llm = Verdict.SKIPPED;
        if (config.llm()) {
            details.put("llm", "LLM validation is not implemented yet");
        }

        return new ValidationResult(overall(rules, llm), score(rules, llm), rules, llm, details);
    }

    private static Verdict overall(Verdict rules, Verdict llm) {
        if (rules == Verdict.REJECTED || llm == Verdict.REJECTED) {
            return Verdict.REJECTED;
        }
        if (rules == Verdict.SKIPPED && llm == Verdict.SKIPPED) {
            return Verdict.SKIPPED;
        }
        return Verdict.VERIFIED;
    }

    private static Double score(Verdict rules, Verdict llm) {
        return switch (overall(rules, llm)) {
            case VERIFIED -> 1.0;
            case REJECTED -> 0.0;
            case SKIPPED -> null;
        };
    }

    /** @return null if the answer is acceptable, otherwise a short reason */
    static String checkStructure(String answer) {
        if (answer == null || answer.isBlank()) {
            return "answer is empty";
        }
        try {
            JsonNode node = JSON.readTree(stripFences(answer));
            return node != null && node.isObject() ? null : "answer is not a JSON object";
        } catch (Exception e) {
            return "answer is not valid JSON";
        }
    }

    /** Models often wrap JSON in a markdown fence. */
    static String stripFences(String text) {
        String t = text.strip();
        if (t.startsWith("```")) {
            int firstNewline = t.indexOf('\n');
            int lastFence = t.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                return t.substring(firstNewline + 1, lastFence).strip();
            }
        }
        return t;
    }
}
