package com.causa.common.utils;

import com.causa.common.constants.LLMConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LLMUtils Tests")
class LLMUtilsTest {

    @Test
    @DisplayName("private constructor throws AssertionError")
    void privateConstructor_throwsAssertionError() throws NoSuchMethodException {
        Constructor<LLMUtils> constructor = LLMUtils.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        assertThatThrownBy(constructor::newInstance)
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(AssertionError.class);
    }

    @Nested
    @DisplayName("verifyModelParams() Tests")
    class VerifyModelParamsTests {

        @ParameterizedTest(name = "Model {0} rejects temperature (>= 4.7)")
        @ValueSource(strings = {
                "claude-opus-4.7",
                "claude-opus-4-7",
                "claude-opus-4_7",
                "claude-opus-4.8",
                "claude-opus-4-8",
                "claude-opus-4_8",
                "claude-opus-4.10",
                "claude-opus-4-10",
                "claude-sonnet-4.7",
                "claude-sonnet-4-7",
                "claude-5",
                "claude-5.0",
                "claude-5-sonnet",
                "anthropic/claude-opus-4.8",
                "anthropic/claude-opus-4.10",
                "anthropic/claude-opus-4-7",
                "anthropic.claude-opus-4-8"
        })
        void claudeModelsEqualOrAboveThreshold_doNotSupportTemperature(String modelName) {
            LLMUtils.ModelCapabilities capabilities = LLMUtils.verifyModelParams(modelName);
            assertThat(capabilities.isSupported("temperature")).isFalse();
            assertThat(capabilities.isSupported(LLMConstants.Fields.TEMPERATURE)).isFalse();
            assertThat(capabilities.isSupported("max_tokens")).isTrue();
        }

        @ParameterizedTest(name = "Model {0} supports temperature (< 4.7)")
        @ValueSource(strings = {
                "claude-sonnet-4-6",
                "claude-opus-4-6",
                "claude-haiku-4-5",
                "claude-3-7-sonnet",
                "claude-3.7-sonnet",
                "claude-3-7-sonnet-20250219",
                "claude-3-5-sonnet",
                "claude-3.5-sonnet",
                "claude-3-5-haiku@20241022",
                "claude-3-opus",
                "claude-2.1",
                "claude-instant-1.2",
                "anthropic/claude-3.7-sonnet",
                "anthropic/claude-3.5-sonnet"
        })
        void claudeModelsBelowThreshold_supportTemperature(String modelName) {
            LLMUtils.ModelCapabilities capabilities = LLMUtils.verifyModelParams(modelName);
            assertThat(capabilities.isSupported("temperature")).isTrue();
            assertThat(capabilities.isSupported(LLMConstants.Fields.TEMPERATURE)).isTrue();
        }

        @ParameterizedTest(name = "Non-Claude model {0} supports temperature")
        @ValueSource(strings = {
                "gpt-4o",
                "gpt-4-turbo",
                "llama-3.1-70b",
                "mistral-large",
                "qwen-2.5-coder",
                "gemini-1.5-pro"
        })
        void nonClaudeModels_supportTemperature(String modelName) {
            LLMUtils.ModelCapabilities capabilities = LLMUtils.verifyModelParams(modelName);
            assertThat(capabilities.isSupported("temperature")).isTrue();
            assertThat(capabilities.isSupported(LLMConstants.Fields.TEMPERATURE)).isTrue();
        }

        @Test
        @DisplayName("null or blank model returns default supported")
        void nullOrBlank_returnsTrue() {
            assertThat(LLMUtils.verifyModelParams(null).isSupported("temperature")).isTrue();
            assertThat(LLMUtils.verifyModelParams("").isSupported("temperature")).isTrue();
            assertThat(LLMUtils.verifyModelParams("   ").isSupported("temperature")).isTrue();
            assertThat(LLMUtils.verifyModelParams("gpt-4o").isSupported(null)).isTrue();
            assertThat(LLMUtils.verifyModelParams("gpt-4o").isSupported("")).isTrue();
        }
    }

    @Nested
    @DisplayName("extractModelVersion() Tests")
    class ExtractModelVersionTests {

        @Test
        @DisplayName("extracts major and minor versions correctly")
        void extractsMajorAndMinor() {
            assertThat(LLMUtils.extractModelVersion("claude-opus-4.10"))
                    .contains(new LLMUtils.ModelVersion(4, 10));
            assertThat(LLMUtils.extractModelVersion("claude-opus-4-8"))
                    .contains(new LLMUtils.ModelVersion(4, 8));
            assertThat(LLMUtils.extractModelVersion("claude-opus-4_8"))
                    .contains(new LLMUtils.ModelVersion(4, 8));
            assertThat(LLMUtils.extractModelVersion("claude-opus-4.7"))
                    .contains(new LLMUtils.ModelVersion(4, 7));
            assertThat(LLMUtils.extractModelVersion("claude-sonnet-4-6"))
                    .contains(new LLMUtils.ModelVersion(4, 6));
            assertThat(LLMUtils.extractModelVersion("claude-3-7-sonnet"))
                    .contains(new LLMUtils.ModelVersion(3, 7));
            assertThat(LLMUtils.extractModelVersion("claude-3.5-sonnet"))
                    .contains(new LLMUtils.ModelVersion(3, 5));
        }

        @Test
        @DisplayName("extracts single major version with minor=0")
        void extractsMajorOnly() {
            assertThat(LLMUtils.extractModelVersion("claude-5"))
                    .contains(new LLMUtils.ModelVersion(5, 0));
            assertThat(LLMUtils.extractModelVersion("claude-5-sonnet"))
                    .contains(new LLMUtils.ModelVersion(5, 0));
            assertThat(LLMUtils.extractModelVersion("claude-3-opus"))
                    .contains(new LLMUtils.ModelVersion(3, 0));
        }

        @Test
        @DisplayName("ModelVersion.isAtLeast compares versions accurately")
        void modelVersion_isAtLeast() {
            var v4_10 = new LLMUtils.ModelVersion(4, 10);
            var v4_7 = new LLMUtils.ModelVersion(4, 7);
            var v4_6 = new LLMUtils.ModelVersion(4, 6);
            var v5_0 = new LLMUtils.ModelVersion(5, 0);
            var v3_7 = new LLMUtils.ModelVersion(3, 7);

            assertThat(v4_10.isAtLeast(4, 7)).isTrue();
            assertThat(v4_7.isAtLeast(4, 7)).isTrue();
            assertThat(v4_6.isAtLeast(4, 7)).isFalse();
            assertThat(v5_0.isAtLeast(4, 7)).isTrue();
            assertThat(v3_7.isAtLeast(4, 7)).isFalse();
        }

        @Test
        @DisplayName("returns empty for non-matching or null strings")
        void nonMatching_returnsEmpty() {
            assertThat(LLMUtils.extractModelVersion("gpt-4o")).isEmpty();
            assertThat(LLMUtils.extractModelVersion(null)).isEmpty();
            assertThat(LLMUtils.extractModelVersion("")).isEmpty();
            assertThat(LLMUtils.extractModelVersion("   ")).isEmpty();
        }
    }

    @Nested
    @DisplayName("isAnthropicClaudeModel() Tests")
    class IsAnthropicClaudeModelTests {

        @Test
        @DisplayName("identifies Claude and Anthropic models")
        void identifiesAnthropicModels() {
            assertThat(LLMUtils.isAnthropicClaudeModel("claude-3-5-sonnet")).isTrue();
            assertThat(LLMUtils.isAnthropicClaudeModel("anthropic/some-model")).isTrue();
            assertThat(LLMUtils.isAnthropicClaudeModel("ANTHROPIC-CLAUDE")).isTrue();
        }

        @Test
        @DisplayName("returns false for non-Anthropic models and blank strings")
        void nonAnthropic_returnsFalse() {
            assertThat(LLMUtils.isAnthropicClaudeModel("gpt-4o")).isFalse();
            assertThat(LLMUtils.isAnthropicClaudeModel("llama-3")).isFalse();
            assertThat(LLMUtils.isAnthropicClaudeModel(null)).isFalse();
            assertThat(LLMUtils.isAnthropicClaudeModel("")).isFalse();
        }
    }
}
