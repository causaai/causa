package com.causa.app.api.validators;

import com.causa.app.api.dto.request.LlmConfigRequest;
import com.causa.app.common.exceptions.ConfigException;
import com.causa.app.core.domain.AuthConfig;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Map;

/**
 * Validates LLM-config upsert requests.
 *
 * <p>Required fields per auth type are declared in {@link #LLM_RULES}.
 * Adding a new auth type = one entry in that map.
 */
@ApplicationScoped
public class ConfigRequestValidator {

    /**
     * Declares which LLM request fields are required for a given auth type.
     *
     * @param requiredAuthFields  auth_config field names that must be non-blank
     * @param needsHeaders        whether auth_config.headers must be a non-empty map
     */
    private record LlmRules(List<String> requiredAuthFields, boolean needsHeaders) {
        static LlmRules of(List<String> auth) {
            return new LlmRules(auth, false);
        }
        static LlmRules headers() {
            return new LlmRules(List.of(), true);
        }
    }

    // -------------------------------------------------------------------------
    // Rules table — one entry per auth type
    // -------------------------------------------------------------------------

    private static final Map<String, LlmRules> LLM_RULES = Map.of(
        "API_KEY",        LlmRules.of(List.of("apiKey")),
        "SA_JSON_KEY",    LlmRules.of(List.of("credentialsJson")),
        "CUSTOM_HEADERS", LlmRules.headers()
    );

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Validates an LLM-config upsert request for the given auth type.
     *
     * @param authType auth type, e.g. {@code "API_KEY"} or {@code "api_key"} (normalised internally)
     * @throws ConfigException if the auth type is unknown or any required field is missing
     */
    public void validateLlm(String authType, LlmConfigRequest request) {
        if (authType == null || authType.isBlank()) {
            throw new ConfigException("auth_config.authType must not be null or blank", "VALIDATION_ERROR");
        }
        LlmRules rules = LLM_RULES.get(authType.toUpperCase());
        if (rules == null) {
            throw new ConfigException("No validator registered for auth type: " + authType, "UNKNOWN_AUTH_TYPE");
        }
        if (request == null) {
            throw new ConfigException("Request body is required for auth type " + authType, "VALIDATION_ERROR");
        }
        requireNonBlank(request.getUrl(), "url is required for " + authType);
        if (request.getModels() == null || request.getModels().isEmpty()) {
            throw new ConfigException("models must not be empty for " + authType, "VALIDATION_ERROR");
        }
        if (request.getAuthConfig() == null) {
            throw new ConfigException("auth_config is required for " + authType, "VALIDATION_ERROR");
        }
        for (String field : rules.requiredAuthFields()) {
            requireNonBlank(authField(request, field), "auth_config." + field + " is required for " + authType);
        }
        if (rules.needsHeaders()) {
            if (request.getAuthConfig().headers() == null || request.getAuthConfig().headers().isEmpty()) {
                throw new ConfigException("auth_config.headers must not be empty for " + authType, "VALIDATION_ERROR");
            }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static void requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new ConfigException(message, "VALIDATION_ERROR");
        }
    }

    private static String authField(LlmConfigRequest request, String field) {
        return resolveAuthField(request.getAuthConfig(), field);
    }

    private static String resolveAuthField(AuthConfig auth, String field) {
        return switch (field) {
            case "apiKey"           -> auth.apiKey();
            case "appKey"           -> auth.appKey();
            case "token"            -> auth.token();
            case "credentialsJson"  -> auth.credentialsJson();
            case "username"         -> auth.username();
            case "password"         -> auth.password();
            default -> null;
        };
    }
}
