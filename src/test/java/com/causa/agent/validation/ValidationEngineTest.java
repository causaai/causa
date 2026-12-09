package com.causa.agent.validation;

import com.causa.agent.registry.Agent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidationEngineTest {

    private static ValidationEngine engine(Boolean rules, Boolean llm) {
        return new ValidationEngine(new Agent.ValidationConfig(llm, rules, null));
    }

    @Test
    void jsonObjectIsVerified() {
        ValidationResult result = engine(true, false).validate("{\"rootCause\":\"oom\"}");

        assertThat(result.verdict()).isEqualTo(Verdict.VERIFIED);
        assertThat(result.score()).isEqualTo(1.0);
        assertThat(result.ruleVerdict()).isEqualTo(Verdict.VERIFIED);
        assertThat(result.llmVerdict()).isEqualTo(Verdict.SKIPPED);
        assertThat(result.details()).containsKey("rules");
        assertThat(result.isRejected()).isFalse();
    }

    @Test
    void markdownFenceIsStrippedBeforeParsing() {
        ValidationResult result = engine(true, false).validate("```json\n{\"a\":1}\n```");

        assertThat(result.verdict()).isEqualTo(Verdict.VERIFIED);
    }

    @Test
    void plainTextIsRejected() {
        ValidationResult result = engine(true, false).validate("the pod crashed");

        assertThat(result.verdict()).isEqualTo(Verdict.REJECTED);
        assertThat(result.score()).isEqualTo(0.0);
        assertThat(result.isRejected()).isTrue();
        assertThat(result.details().get("rules")).isEqualTo("answer is not valid JSON");
    }

    @Test
    void jsonArrayIsRejectedBecauseAnObjectIsRequired() {
        ValidationResult result = engine(true, false).validate("[1,2]");

        assertThat(result.verdict()).isEqualTo(Verdict.REJECTED);
        assertThat(result.details().get("rules")).isEqualTo("answer is not a JSON object");
    }

    @Test
    void nullAndBlankAnswersAreRejected() {
        assertThat(engine(true, false).validate(null).verdict()).isEqualTo(Verdict.REJECTED);
        assertThat(engine(true, false).validate("   ").details().get("rules")).isEqualTo("answer is empty");
    }

    @Test
    void noChecksEnabledIsSkippedWithNoScore() {
        ValidationResult result = engine(false, false).validate("anything");

        assertThat(result.verdict()).isEqualTo(Verdict.SKIPPED);
        assertThat(result.score()).isNull();
        assertThat(result.details()).isEmpty();
    }

    @Test
    void llmCheckIsReportedAsNotImplementedAndDoesNotVerify() {
        ValidationResult result = engine(false, true).validate("{\"a\":1}");

        assertThat(result.llmVerdict()).isEqualTo(Verdict.SKIPPED);
        assertThat(result.verdict()).isEqualTo(Verdict.SKIPPED);
        assertThat(result.details().get("llm")).isEqualTo("LLM validation is not implemented yet");
    }

    @Test
    void rulesRejectionWinsEvenWhenLlmCheckIsEnabled() {
        ValidationResult result = engine(true, true).validate("nope");

        assertThat(result.verdict()).isEqualTo(Verdict.REJECTED);
    }

    @Test
    void stripFencesLeavesUnfencedAndUnclosedTextAlone() {
        assertThat(ValidationEngine.stripFences("  {\"a\":1} ")).isEqualTo("{\"a\":1}");
        assertThat(ValidationEngine.stripFences("```json{\"a\":1}")).isEqualTo("```json{\"a\":1}");
    }

    @Test
    void configIsRequired() {
        assertThatThrownBy(() -> new ValidationEngine(null)).isInstanceOf(NullPointerException.class);
    }
}
