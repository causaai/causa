package com.causa.app.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.api.dto.request.LlmConfigRequest;
import com.causa.app.api.validators.ConfigRequestValidator;
import com.causa.app.common.constants.ConfigConstants;
import com.causa.app.common.exceptions.ConfigException;
import com.causa.app.common.utils.EncryptionUtils;
import com.causa.app.core.domain.AuthConfig;
import com.causa.app.core.domain.LlmConfig;
import com.causa.app.core.services.impl.LlmConfigServiceImpl;
import com.causa.app.infrastructure.persistence.repositories.InMemoryLlmConfigRepository;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Service and validator tests. No REST and no Quarkus: the service is built by hand around the in-memory repository.
 * Outside Quarkus, the encryption key has to be given as a system property (test-only, public key).
 */
class LlmConfigServiceTest {

    static {
        System.setProperty("causa.encryption.key", "Y2F1c2EtZGV2LWluc2VjdXJlLWRvLW5vdC11c2UtcHI=");
    }

    private static final String SECRET = "sk-test-123";

    private InMemoryLlmConfigRepository repository;
    private LlmConfigCache cache;
    private LlmConfigServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryLlmConfigRepository();
        cache = new LlmConfigCache(repository);
        service = new LlmConfigServiceImpl(repository, cache, new ConfigRequestValidator());
    }

    private static LlmConfigRequest apiKeyRequest(boolean active) {
        LlmConfigRequest r = new LlmConfigRequest();
        r.setUrl("https://api.example.com");
        r.setModels(List.of("model-a"));
        r.setIsActive(active);
        r.setAuthConfig(new AuthConfig("API_KEY", SECRET, null, null, null, null, null, null));
        return r;
    }

    // ---- save / read ----

    @Test
    void upsertSavesAndMasksTheApiKeyInTheResult() {
        LlmConfig saved = service.upsert("anthropic", apiKeyRequest(true));

        assertEquals(ConfigConstants.LlmProvider.ANTHROPIC, saved.getProvider());
        assertTrue(saved.getId().startsWith("llm_cnf_"));
        assertEquals(ConfigConstants.MASKED_VALUE, saved.getAuthConfig().apiKey());
    }

    @Test
    void apiKeyIsStoredEncryptedNotAsPlainText() {
        service.upsert("anthropic", apiKeyRequest(true));

        String stored = repository.findByProvider("ANTHROPIC").orElseThrow().getAuthConfig().apiKey();
        assertNotEquals(SECRET, stored);
        assertEquals(SECRET, EncryptionUtils.decrypt(stored));
    }

    @Test
    void listAllMasksSecretsAndCacheHoldsDecryptedValue() {
        service.upsert("anthropic", apiKeyRequest(true));

        assertEquals(ConfigConstants.MASKED_VALUE, service.listAll().get(0).getAuthConfig().apiKey());
        assertEquals(SECRET, cache.getActive().orElseThrow().getAuthConfig().apiKey());
    }

    @Test
    void getByProviderIsCaseInsensitiveAndMasked() {
        service.upsert("vertex_ai", apiKeyRequest(false));

        LlmConfig found = service.getByProvider("Vertex_Ai");
        assertEquals(ConfigConstants.LlmProvider.VERTEX_AI, found.getProvider());
        assertEquals(ConfigConstants.MASKED_VALUE, found.getAuthConfig().apiKey());
    }

    @Test
    void upsertingTheSameProviderKeepsItsIdAndCreationTime() {
        LlmConfig first = service.upsert("anthropic", apiKeyRequest(true));
        LlmConfig second = service.upsert("anthropic", apiKeyRequest(true));

        assertEquals(first.getId(), second.getId());
        assertEquals(first.getCreatedAt(), second.getCreatedAt());
        assertEquals(1, service.listAll().size());
    }

    // ---- only one active ----

    @Test
    void activatingOneProviderDeactivatesTheOthers() {
        service.upsert("anthropic", apiKeyRequest(true));
        service.upsert("vertex_ai", apiKeyRequest(true));

        assertFalse(service.getByProvider("anthropic").isActive());
        assertTrue(service.getByProvider("vertex_ai").isActive());
        assertEquals(ConfigConstants.LlmProvider.VERTEX_AI, service.getActive().orElseThrow().getProvider());
    }

    @Test
    void failedSaveKeepsThePreviousActiveProvider() {
        // save() fails only for the new provider, after deactivateAll() already ran
        InMemoryLlmConfigRepository failing = new InMemoryLlmConfigRepository() {
            @Override
            public LlmConfig save(LlmConfig config) {
                if (config.getProvider() == ConfigConstants.LlmProvider.ANTHROPIC && config.isActive()
                        && findByProvider("ANTHROPIC").isEmpty()) {
                    throw new IllegalStateException("simulated save failure");
                }
                return super.save(config);
            }
        };
        LlmConfigCache failingCache = new LlmConfigCache(failing);
        LlmConfigServiceImpl svc = new LlmConfigServiceImpl(failing, failingCache, new ConfigRequestValidator());
        svc.upsert("vertex_ai", apiKeyRequest(true));

        assertThrows(IllegalStateException.class, () -> svc.upsert("anthropic", apiKeyRequest(true)));

        assertTrue(failing.findByProvider("VERTEX_AI").orElseThrow().isActive());
        assertEquals(1, failing.findAll().size());
    }

    @Test
    void concurrentActivationsLeaveExactlyOneProviderActive() throws Exception {
        String[] providers = {"bob", "anthropic", "vertex_ai"};
        for (int round = 0; round < 300; round++) {
            repository = new InMemoryLlmConfigRepository();
            cache = new LlmConfigCache(repository);
            service = new LlmConfigServiceImpl(repository, cache, new ConfigRequestValidator());

            ExecutorService pool = Executors.newFixedThreadPool(providers.length);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (String p : providers) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return service.upsert(p, apiKeyRequest(true));
                }));
            }
            go.countDown();
            for (Future<?> f : futures) f.get();
            pool.shutdown();

            long active = service.listAll().stream().filter(LlmConfig::isActive).count();
            assertEquals(1, active, "round " + round + ": exactly one provider must be active");
            assertEquals(1, cache.getAll().stream().filter(LlmConfig::isActive).count());
        }
    }

    // ---- delete ----

    @Test
    void deleteRemovesAnInactiveProvider() {
        service.upsert("anthropic", apiKeyRequest(true));
        service.upsert("vertex_ai", apiKeyRequest(true));

        service.delete("anthropic");

        assertEquals(1, service.listAll().size());
    }

    @Test
    void deleteIsRefusedForTheActiveProvider() {
        service.upsert("anthropic", apiKeyRequest(true));

        ConfigException e = assertThrows(ConfigException.class, () -> service.delete("anthropic"));
        assertEquals("CONFLICT", e.getErrorType());
        assertEquals(1, service.listAll().size());
    }

    @Test
    void deleteOfAnUnknownProviderFails() {
        ConfigException e = assertThrows(ConfigException.class, () -> service.delete("bob"));
        assertEquals("NOT_FOUND", e.getErrorType());
    }

    // ---- validation ----

    @Test
    void unknownProviderIsRejected() {
        ConfigException e = assertThrows(ConfigException.class, () -> service.upsert("openai", apiKeyRequest(true)));
        assertEquals("UNKNOWN_PROVIDER", e.getErrorType());
    }

    @Test
    void missingAuthConfigIsRejected() {
        LlmConfigRequest r = apiKeyRequest(true);
        r.setAuthConfig(null);

        ConfigException e = assertThrows(ConfigException.class, () -> service.upsert("anthropic", r));
        assertEquals("VALIDATION_ERROR", e.getErrorType());
    }

    @Test
    void unknownAuthTypeIsRejected() {
        LlmConfigRequest r = apiKeyRequest(true);
        r.setAuthConfig(new AuthConfig("BASIC", SECRET, null, null, null, null, null, null));

        ConfigException e = assertThrows(ConfigException.class, () -> service.upsert("anthropic", r));
        assertEquals("UNKNOWN_AUTH_TYPE", e.getErrorType());
    }

    @Test
    void apiKeyAuthRequiresAnApiKey() {
        LlmConfigRequest r = apiKeyRequest(true);
        r.setAuthConfig(new AuthConfig("API_KEY", " ", null, null, null, null, null, null));

        assertThrows(ConfigException.class, () -> service.upsert("anthropic", r));
    }

    @Test
    void urlAndModelsAreRequired() {
        LlmConfigRequest noUrl = apiKeyRequest(true);
        noUrl.setUrl(null);
        assertThrows(ConfigException.class, () -> service.upsert("anthropic", noUrl));

        LlmConfigRequest noModels = apiKeyRequest(true);
        noModels.setModels(List.of());
        assertThrows(ConfigException.class, () -> service.upsert("anthropic", noModels));
    }

    @Test
    void customHeadersAuthRequiresHeadersAndEncryptsThem() {
        LlmConfigRequest r = apiKeyRequest(true);
        r.setAuthConfig(new AuthConfig("CUSTOM_HEADERS", null, null, null, null, Map.of(), null, null));
        assertThrows(ConfigException.class, () -> service.upsert("bob", r));

        r.setAuthConfig(new AuthConfig("CUSTOM_HEADERS", null, null, null, null, Map.of("X-Key", SECRET), null, null));
        LlmConfig saved = service.upsert("bob", r);
        assertEquals(ConfigConstants.MASKED_VALUE, saved.getAuthConfig().headers().get("X-Key"));
        String stored = repository.findByProvider("BOB").orElseThrow().getAuthConfig().headers().get("X-Key");
        assertEquals(SECRET, EncryptionUtils.decrypt(stored));
    }
}
