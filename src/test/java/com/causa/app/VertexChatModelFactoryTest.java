package com.causa.app;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.llm.DefaultChatModelFactory;
import com.causa.app.llm.LlmConfig;
import com.causa.app.spec.AgentSpec;
import com.causa.app.spec.SpecException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class VertexChatModelFactoryTest {

    private static LlmConfig.Provider provider(String type, String project, String location, String credentialsJson) {
        return new LlmConfig.Provider() {
            public String type() { return type; }
            public Optional<String> project() { return Optional.ofNullable(project); }
            public Optional<String> location() { return Optional.ofNullable(location); }
            public Optional<String> credentialsJson() { return Optional.ofNullable(credentialsJson); }
        };
    }

    private final AgentSpec.Llm llm = new AgentSpec.Llm("vertex", "claude-sonnet-4-5@20250929", 0.2, 1);
    private final DefaultChatModelFactory factory = new DefaultChatModelFactory();

    @Test
    void missingProjectFailsWithConfigKeyInMessage() {
        SpecException e = assertThrows(SpecException.class,
                () -> factory.create("vertex", provider("vertex-ai-anthropic", "", "us-east5", null), llm, 100));
        assertTrue(e.getMessage().contains("causa.llm.providers.vertex.project"), e.getMessage());
    }

    @Test
    void missingLocationFails() {
        SpecException e = assertThrows(SpecException.class,
                () -> factory.create("vertex", provider("vertex-ai-anthropic", "p", null, null), llm, 100));
        assertTrue(e.getMessage().contains("location"), e.getMessage());
    }

    @Test
    void unsupportedTypeFails() {
        assertThrows(SpecException.class, () -> factory.create("x", provider("openai", "p", "l", null), llm, 100));
    }

    @Test
    void invalidCredentialsJsonFails() {
        SpecException e = assertThrows(SpecException.class,
                () -> factory.create("vertex", provider("vertex-ai-anthropic", "p", "us-east5", "!!not-base64!!"), llm, 100));
        assertTrue(e.getMessage().contains("authentication failed"), e.getMessage());
    }
}
