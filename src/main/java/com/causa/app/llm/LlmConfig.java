package com.causa.app.llm;

import io.smallrye.config.ConfigMapping;
import java.util.Map;
import java.util.Optional;

/**
 * LLM providers, configured in application.properties under causa.llm.providers.&lt;name&gt;.
 * Agents name a provider; credentials never appear in agent files. Values come from environment
 * variables, e.g. causa.llm.providers.vertex.project=${GCP_PROJECT:}.
 */
@ConfigMapping(prefix = "causa.llm")
public interface LlmConfig {

    Map<String, Provider> providers();

    interface Provider {
        /** Provider implementation, currently only "vertex-ai-anthropic". */
        String type();

        Optional<String> project();

        Optional<String> location();

        /** Optional base64 service-account key JSON. When absent, Application Default Credentials are used. */
        Optional<String> credentialsJson();
    }
}
