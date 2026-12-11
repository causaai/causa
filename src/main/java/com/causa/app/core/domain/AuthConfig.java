package com.causa.app.core.domain;

import com.causa.app.common.constants.ConfigConstants;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * Credentials for one LLM provider. Only the fields that match the chosen auth type are filled in.
 *
 * <pre>
 *   API_KEY:         authType, apiKey*
 *   SA_JSON_KEY:     authType, credentialsJson*
 *   CUSTOM_HEADERS:  authType, headers*
 * </pre>
 *
 * <p>Fields marked * are encrypted when stored and masked as {@code ********} in responses.
 * Null fields are left out of the JSON.
 *
 * @see ConfigConstants#SENSITIVE_AUTH_FIELDS
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthConfig(

    String authType,             // plain: API_KEY | SA_JSON_KEY | CUSTOM_HEADERS

    String apiKey,               // secret: API_KEY
    String appKey,               // secret: kept so the request/response shape matches mvp_demo
    String token,                // secret: kept so the request/response shape matches mvp_demo

    String credentialsJson,      // secret: SA_JSON_KEY service-account JSON
    Map<String, String> headers, // secret: CUSTOM_HEADERS

    String username,             // plain
    String password              // secret
) {}
