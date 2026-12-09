package com.causa.app.llm;

import com.causa.app.spec.AgentSpec;
import com.causa.app.spec.SpecException;
import com.google.auth.oauth2.GoogleCredentials;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.vertexai.anthropic.VertexAiAnthropicChatModel;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;

/**
 * Vertex AI (Claude) chat models. Authentication:
 * <ol>
 *   <li>causa.llm.providers.&lt;name&gt;.credentials-json: base64 service-account key JSON, if configured</li>
 *   <li>otherwise Google Application Default Credentials (GOOGLE_APPLICATION_CREDENTIALS,
 *       gcloud application-default login, or the attached service account / Workload Identity)</li>
 * </ol>
 */
@ApplicationScoped
@DefaultBean
public class DefaultChatModelFactory implements ChatModelFactory {

    @Override
    public ChatModel create(String providerName, LlmConfig.Provider provider, AgentSpec.Llm llm, Integer maxTokens) {
        String type = provider.type();
        if (!type.equals("vertex-ai-anthropic")) {
            throw new SpecException("Unsupported LLM provider type '" + type + "' (supported: vertex-ai-anthropic)");
        }
        // Resolve everything up front so a missing project, location or credential fails the build.
        String project = required(providerName, "project", provider.project());
        String location = required(providerName, "location", provider.location());
        GoogleCredentials credentials = credentials(providerName, provider);

        VertexAiAnthropicChatModel.VertexAiAnthropicChatModelBuilder b = VertexAiAnthropicChatModel.builder()
                .project(project)
                .location(location)
                .credentials(credentials)
                .modelName(llm.model())
                .maxTokens(maxTokens != null ? maxTokens : 1024);
        if (llm.temperature() != null) {
            b.temperature(llm.temperature());
        }
        return b.build();
    }

    private static String required(String providerName, String key, java.util.Optional<String> value) {
        return value.filter(v -> !v.isBlank()).orElseThrow(() -> new SpecException(
                "LLM provider '" + providerName + "' has no '" + key + "'. Set causa.llm.providers." + providerName
                        + "." + key + " in application.properties (by default from the environment)."));
    }

    private static GoogleCredentials credentials(String providerName, LlmConfig.Provider provider) {
        try {
            String json = provider.credentialsJson().filter(v -> !v.isBlank()).orElse(null);
            if (json != null) {
                byte[] key = Base64.getDecoder().decode(json.strip());
                return GoogleCredentials.fromStream(new ByteArrayInputStream(key));
            }
            return GoogleCredentials.getApplicationDefault();
        } catch (IOException | IllegalArgumentException e) {
            throw new SpecException("Vertex AI authentication failed for provider '" + providerName + "': "
                    + e.getMessage()
                    + ". Set GOOGLE_APPLICATION_CREDENTIALS, run 'gcloud auth application-default login',"
                    + " or set causa.llm.providers." + providerName + ".credentials-json.", e);
        }
    }
}
