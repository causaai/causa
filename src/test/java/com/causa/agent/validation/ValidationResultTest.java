package com.causa.agent.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidationResultTest {

    @Test
    void detailsAreCopiedAndImmutable() {
        Map<String, Object> source = new java.util.HashMap<>(Map.of("rules", "ok"));
        ValidationResult result = new ValidationResult(Verdict.VERIFIED, 1.0, Verdict.VERIFIED, Verdict.SKIPPED, source);
        source.put("later", "change");

        assertThat(result.details()).containsOnlyKeys("rules");
        assertThatThrownBy(() -> result.details().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullDetailsBecomeEmpty() {
        ValidationResult result = new ValidationResult(Verdict.SKIPPED, null, Verdict.SKIPPED, Verdict.SKIPPED, null);

        assertThat(result.details()).isEmpty();
    }

    @Test
    void verdictsAreRequired() {
        assertThatThrownBy(() -> new ValidationResult(null, null, Verdict.SKIPPED, Verdict.SKIPPED, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ValidationResult(Verdict.SKIPPED, null, null, Verdict.SKIPPED, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ValidationResult(Verdict.SKIPPED, null, Verdict.SKIPPED, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void isRejectedOnlyForRejectedVerdict() {
        assertThat(new ValidationResult(Verdict.REJECTED, 0.0, Verdict.REJECTED, Verdict.SKIPPED, null).isRejected()).isTrue();
        assertThat(new ValidationResult(Verdict.VERIFIED, 1.0, Verdict.VERIFIED, Verdict.SKIPPED, null).isRejected()).isFalse();
        assertThat(new ValidationResult(Verdict.SKIPPED, null, Verdict.SKIPPED, Verdict.SKIPPED, null).isRejected()).isFalse();
    }

    @Test
    void jsonHasNoDerivedFieldsAndOmitsAbsentScore() throws Exception {
        ObjectMapper json = new ObjectMapper();

        var verified = json.readTree(json.writeValueAsString(
                new ValidationResult(Verdict.VERIFIED, 1.0, Verdict.VERIFIED, Verdict.SKIPPED, Map.of("rules", "ok"))));
        assertThat(verified.has("rejected")).isFalse();
        assertThat(verified.get("verdict").asText()).isEqualTo("VERIFIED");
        assertThat(verified.get("score").asDouble()).isEqualTo(1.0);

        var skipped = json.readTree(json.writeValueAsString(
                new ValidationResult(Verdict.SKIPPED, null, Verdict.SKIPPED, Verdict.SKIPPED, null)));
        assertThat(skipped.has("score")).isFalse();
    }
}
