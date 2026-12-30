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
    @DisplayName("supportsTemperature() Tests")
    class SupportsTemperatureTests {

        @ParameterizedTest(name = "Model {0} rejects temperature (>= 4.7)")
        @ValueSource(strings = {
                "claude-opus-4.7",
                "claude-opus-4-7",
                "claude-opus-4_7",
                "claude-opus-4.8",
                "claude-opus-4-8",
                "claude-opus-4_8",
                "claude-sonnet-4.7",
                "claude-sonnet-4-7",
                "claude-5",
                "claude-5.0",
                "claude-5-sonnet",
                "anthropic/claude-opus-4.8",
                "anthropic/claude-opus-4-7",
                "anthropic.claude-opus-4-8"
        })
        void claudeModelsEqualOrAboveThreshold_doNotSupportTemperature(String modelName) {
            assertThat(LLMUtils.supportsTemperature(modelName)).isFalse();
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
            assertThat(LLMUtils.supportsTemperature(modelName)).isTrue();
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
            assertThat(LLMUtils.supportsTemperature(modelName)).isTrue();
        }

        @Test
        @DisplayName("null or blank model returns true")
        void nullOrBlank_returnsTrue() {
            assertThat(LLMUtils.supportsTemperature(null)).isTrue();
            assertThat(LLMUtils.supportsTemperature("")).isTrue();
            assertThat(LLMUtils.supportsTemperature("   ")).isTrue();
        }
    }

    @Nested
    @DisplayName("isParameterSupported() Tests")
    class IsParameterSupportedTests {

        @Test
        @DisplayName("temperature parameter check delegates to supportsTemperature")
        void temperatureParam_delegatesToSupportsTemperature() {
            assertThat(LLMUtils.isParameterSupported("claude-opus-4.8", "temperature")).isFalse();
            assertThat(LLMUtils.isParameterSupported("claude-opus-4.8", LLMConstants.Fields.TEMPERATURE)).isFalse();
            assertThat(LLMUtils.isParameterSupported("claude-3-7-sonnet", "temperature")).isTrue();
            assertThat(LLMUtils.isParameterSupported("gpt-4o", "temperature")).isTrue();
        }

        @Test
        @DisplayName("other parameters default to supported")
        void otherParams_returnTrue() {
            assertThat(LLMUtils.isParameterSupported("claude-opus-4.8", "max_tokens")).isTrue();
            assertThat(LLMUtils.isParameterSupported("claude-opus-4.8", "top_p")).isTrue();
            assertThat(LLMUtils.isParameterSupported("claude-opus-4.8", null)).isTrue();
            assertThat(LLMUtils.isParameterSupported("claude-opus-4.8", "")).isTrue();
        }
    }

    @Nested
    @DisplayName("extractModelVersion() Tests")
    class ExtractModelVersionTests {

        @Test
        @DisplayName("extracts major and minor versions correctly")
        void extractsMajorAndMinor() {
            assertThat(LLMUtils.extractModelVersion("claude-opus-4.8")).contains(4.8);
            assertThat(LLMUtils.extractModelVersion("claude-opus-4-8")).contains(4.8);
            assertThat(LLMUtils.extractModelVersion("claude-opus-4_8")).contains(4.8);
            assertThat(LLMUtils.extractModelVersion("claude-opus-4.7")).contains(4.7);
            assertThat(LLMUtils.extractModelVersion("claude-sonnet-4-6")).contains(4.6);
            assertThat(LLMUtils.extractModelVersion("claude-3-7-sonnet")).contains(3.7);
            assertThat(LLMUtils.extractModelVersion("claude-3.5-sonnet")).contains(3.5);
        }

        @Test
        @DisplayName("extracts single major version as .0")
        void extractsMajorOnly() {
            assertThat(LLMUtils.extractModelVersion("claude-5")).contains(5.0);
            assertThat(LLMUtils.extractModelVersion("claude-5-sonnet")).contains(5.0);
            assertThat(LLMUtils.extractModelVersion("claude-3-opus")).contains(3.0);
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
