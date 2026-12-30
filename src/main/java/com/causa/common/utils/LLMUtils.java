package com.causa.common.utils;

import com.causa.common.constants.LLMConstants;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * LLM Utilities
 *
 * <p>Utility class for checking and verifying parameter support (such as {@code temperature}) across
 * various LLM models and versions.
 *
 * <p>Context: Newer Anthropic Claude models (version 4.7+, such as {@code claude-opus-4.7},
 * {@code claude-opus-4.8}, and Claude 5+) deprecate or reject the {@code temperature}
 * parameter, returning HTTP 400 Bad Request when included. Older versions (&lt; 4.7, such as
 * Claude 3.5, Claude 3.7, Claude Sonnet 4.6, Claude Haiku 4.5) support it.
 * <p>TODO: Configure model parameter capabilities dynamically (e.g., via OpenRouter / provider
 * capabilities endpoint or DB configuration) rather than static version checks.
 *
 * @since 0.0.1
 */
public final class LLMUtils {

    /**
     * Regex pattern to extract major and minor version numbers from Anthropic / Claude model names.
     * Matches patterns like:
     * <ul>
     *   <li>{@code claude-opus-4.8} / {@code claude-opus-4-8} / {@code claude-opus-4_8} &rarr; 4.8</li>
     *   <li>{@code claude-opus-4.7} / {@code claude-opus-4-7} &rarr; 4.7</li>
     *   <li>{@code claude-sonnet-4-6} &rarr; 4.6</li>
     *   <li>{@code claude-3-7-sonnet} / {@code claude-3.7-sonnet} &rarr; 3.7</li>
     *   <li>{@code claude-3-5-sonnet} / {@code claude-3.5-sonnet} &rarr; 3.5</li>
     *   <li>{@code claude-5} / {@code claude-5-sonnet} &rarr; 5.0</li>
     * </ul>
     */
    private static final Pattern CLAUDE_VERSION_PATTERN =
            Pattern.compile("(?i)(?:claude|anthropic)[^0-9]*(\\d+)(?:[._\\-](\\d+))?");

    /**
     * Anthropic Claude major version threshold for temperature deprecation.
     */
    private static final int CLAUDE_TEMP_MAJOR_THRESHOLD = 4;

    /**
     * Anthropic Claude minor version threshold at major version 4 for temperature deprecation.
     */
    private static final int CLAUDE_TEMP_MINOR_THRESHOLD = 7;

    private LLMUtils() {
        throw new AssertionError("Utility class cannot be instantiated");
    }

    /**
     * Generic parameter verification function for a given model.
     *
     * <p>Identifies unsupported parameters for the specified model without side effects.
     *
     * @param modelName the LLM model name/identifier
     * @return {@link ModelCapabilities} describing the supported parameters for the model
     */
    public static ModelCapabilities verifyModelParams(String modelName) {
        Set<String> unsupported = new HashSet<>();

        // TODO: verify params dynamically (e.g. via OpenRouter / provider capabilities schema)
        if (modelName != null && !modelName.isBlank() && isAnthropicClaudeModel(modelName)) {
            Optional<ModelVersion> versionOpt = extractModelVersion(modelName);
            if (versionOpt.isPresent() && versionOpt.get().isAtLeast(CLAUDE_TEMP_MAJOR_THRESHOLD, CLAUDE_TEMP_MINOR_THRESHOLD)) {
                unsupported.add(LLMConstants.Fields.TEMPERATURE);
            }
        }

        return new ModelCapabilities(unsupported);
    }

    /**
     * Extracts the structured model version from a model identifier.
     *
     * @param modelName the model identifier (e.g., "claude-opus-4-8", "claude-opus-4.10", "claude-3.7-sonnet")
     * @return an {@link Optional} containing the parsed {@link ModelVersion}, or empty if unrecognized
     */
    public static Optional<ModelVersion> extractModelVersion(String modelName) {
        if (modelName == null || modelName.isBlank()) {
            return Optional.empty();
        }

        Matcher matcher = CLAUDE_VERSION_PATTERN.matcher(modelName);
        if (matcher.find()) {
            try {
                int major = Integer.parseInt(matcher.group(1));
                String minorStr = matcher.group(2);
                int minor = (minorStr != null && !minorStr.isBlank()) ? Integer.parseInt(minorStr) : 0;
                return Optional.of(new ModelVersion(major, minor));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }

        return Optional.empty();
    }

    /**
     * Structured model version with major and minor integer components.
     *
     * @param major major version number
     * @param minor minor version number
     */
    public record ModelVersion(int major, int minor) {

        /**
         * Checks if this version is greater than or equal to the specified target major and minor version.
         *
         * @param targetMajor target major version
         * @param targetMinor target minor version
         * @return {@code true} if this version &gt;= target version
         */
        public boolean isAtLeast(int targetMajor, int targetMinor) {
            return this.major > targetMajor || (this.major == targetMajor && this.minor >= targetMinor);
        }
    }

    /**
     * Checks whether the model identifier belongs to the Anthropic / Claude model family.
     *
     * @param modelName the model identifier
     * @return {@code true} if model name indicates an Anthropic Claude model
     */
    public static boolean isAnthropicClaudeModel(String modelName) {
        if (modelName == null || modelName.isBlank()) {
            return false;
        }
        String lower = modelName.toLowerCase();
        return lower.contains("claude") || lower.contains("anthropic");
    }

    /**
     * Model parameter capabilities container.
     *
     * <p>Encapsulates parameter compatibility in a generic, parameter-agnostic way.
     *
     * @param unsupportedParameters set of parameter names unsupported by the model (case-insensitive)
     */
    public record ModelCapabilities(Set<String> unsupportedParameters) {

        public ModelCapabilities {
            unsupportedParameters = unsupportedParameters != null
                    ? unsupportedParameters.stream()
                            .map(String::toLowerCase)
                            .collect(Collectors.toUnmodifiableSet())
                    : Set.of();
        }

        /**
         * Checks if a given parameter name is supported by the model.
         *
         * @param parameterName the parameter name (e.g. "temperature", "max_tokens", "reasoning")
         * @return {@code true} if supported, {@code false} if explicitly marked unsupported
         */
        public boolean isSupported(String parameterName) {
            if (parameterName == null || parameterName.isBlank()) {
                return true;
            }
            return !unsupportedParameters.contains(parameterName.toLowerCase());
        }
    }
}
