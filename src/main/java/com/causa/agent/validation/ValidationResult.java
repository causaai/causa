package com.causa.agent.validation;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Result of an agent validating its own answer. Carried in {@code AgentResult.validationResult}.
 *
 * @param verdict     overall verdict. {@link Verdict#SKIPPED} when no check ran
 * @param score       1.0 when verified, 0.0 when rejected, absent when skipped
 * @param ruleVerdict verdict of the rule-based checks
 * @param llmVerdict  verdict of the LLM-based check
 * @param details     short reason per check, keyed {@code rules} and {@code llm}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ValidationResult(
        Verdict verdict,
        Double score,
        Verdict ruleVerdict,
        Verdict llmVerdict,
        Map<String, Object> details
) {
    public ValidationResult {
        Objects.requireNonNull(verdict, "verdict");
        Objects.requireNonNull(ruleVerdict, "ruleVerdict");
        Objects.requireNonNull(llmVerdict, "llmVerdict");
        details = details != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(details))
                : Collections.emptyMap();
    }

    @JsonIgnore
    public boolean isRejected() {
        return verdict == Verdict.REJECTED;
    }
}
