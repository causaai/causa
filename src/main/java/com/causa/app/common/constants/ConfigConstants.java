package com.causa.app.common.constants;

import com.causa.app.core.domain.AuthConfig;

import java.util.Map;
import java.util.Set;

/**
 * Constants for the LLM config API: allowed providers, auth types and which credential fields are secret.
 */
public final class ConfigConstants {

    private ConfigConstants() {
        throw new AssertionError("Utility class cannot be instantiated");
    }

    /** Value returned in place of any secret on read. */
    public static final String MASKED_VALUE = "********";

    /** LLM providers accepted in {@code PUT /api/v1/configs/llm/{provider}}. */
    public enum LlmProvider { BOB, ANTHROPIC, VERTEX_AI }

    /** LLM authentication strategies. They decide which {@link AuthConfig} fields are required. */
    public enum LlmAuthType { API_KEY, SA_JSON_KEY, CUSTOM_HEADERS }

    /**
     * Secret {@link AuthConfig} fields per auth type. These are encrypted on write and masked on read.
     * Keyed by the {@link LlmAuthType} name.
     */
    public static final Map<String, Set<String>> SENSITIVE_AUTH_FIELDS = Map.of(
        "API_KEY",        Set.of("apiKey"),
        "SA_JSON_KEY",    Set.of("credentialsJson"),
        "CUSTOM_HEADERS", Set.of("headers")
    );
}
