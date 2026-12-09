package com.causa.app.config;

import com.causa.app.common.logging.CausaLogger;
import com.causa.app.common.utils.EncryptionUtils;
import com.causa.app.core.domain.AuthConfig;
import com.causa.app.core.domain.LlmConfig;
import com.causa.app.core.ports.LlmConfigRepository;
import com.causa.app.core.services.impl.LlmConfigServiceImpl;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * In-memory cache of the LLM provider configs.
 *
 * <p>Holds the full list of LLM provider configs and a direct reference to the
 * currently active one, with secrets already decrypted for internal use.
 * Reads ({@link #getAll()}, {@link #getActive()}) never touch the repository.
 * {@link LlmConfigServiceImpl} calls {@link #refresh()} after every write.
 *
 * <p>Thread-safe: both snapshots are held in {@link AtomicReference}s, so concurrent
 * reads during a refresh are safe.
 */
@ApplicationScoped
public class LlmConfigCache {

    private static final CausaLogger log = CausaLogger.getLogger(LlmConfigCache.class);

    private final LlmConfigRepository repository;

    /** Snapshot of all provider rows — replaced atomically on refresh. */
    private final AtomicReference<List<LlmConfig>> allConfigs =
            new AtomicReference<>(List.of());

    /** Currently active provider — null when none is active. */
    private final AtomicReference<LlmConfig> activeConfig =
            new AtomicReference<>(null);

    @Inject
    public LlmConfigCache(LlmConfigRepository repository) {
        this.repository = repository;
    }

    /**
     * Returns all LLM provider configs from cache (no repository call).
     *
     * @return immutable snapshot of all configs
     */
    public List<LlmConfig> getAll() {
        return allConfigs.get();
    }

    /**
     * Returns the currently active LLM provider config from cache (no repository call).
     *
     * @return the active config, or empty if none is active
     */
    public Optional<LlmConfig> getActive() {
        return Optional.ofNullable(activeConfig.get());
    }

    /**
     * Reloads the cache from the repository.
     *
     * <p>A failure here is non-fatal — the stale cache is preserved until the next
     * successful refresh.
     */
    public void refresh() {
        try {
            List<LlmConfig> fresh = List.copyOf(
                repository.findAll().stream()
                    .map(LlmConfigCache::decryptSensitiveFields)
                    .toList()
            );
            LlmConfig active = fresh.stream()
                    .filter(LlmConfig::isActive)
                    .findFirst()
                    .orElse(null);

            allConfigs.set(fresh);
            activeConfig.set(active);

            log.info("LlmConfigCache refreshed")
                    .field("total", fresh.size())
                    .field("activeProvider", active != null ? active.getProvider().name() : "none")
                    .log();
        } catch (Exception e) {
            log.warn("LlmConfigCache refresh failed — stale cache preserved")
                    .field("error", e.getMessage())
                    .log();
        }
    }

    /**
     * Decrypts sensitive {@link AuthConfig} fields so the cache holds plaintext values
     * ready for use by internal consumers.
     *
     * <p>The repository holds AES-256-GCM ciphertext; only the cache-internal copy is
     * decrypted — the encrypted values stay in the repository unchanged.
     */
    private static LlmConfig decryptSensitiveFields(LlmConfig config) {
        AuthConfig auth = config.getAuthConfig();
        if (auth == null) return config;

        AuthConfig decrypted = new AuthConfig(
            auth.authType(),
            tryDecrypt(auth.apiKey()),
            tryDecrypt(auth.appKey()),
            tryDecrypt(auth.token()),
            tryDecrypt(auth.credentialsJson()),
            auth.headers() != null
                ? auth.headers().entrySet().stream().collect(
                    java.util.stream.Collectors.toMap(
                        java.util.Map.Entry::getKey,
                        e -> { try { return EncryptionUtils.decrypt(e.getValue()); } catch (Exception ex) { return e.getValue(); } }
                    ))
                : auth.headers(),
            auth.username(),
            tryDecrypt(auth.password())
        );

        return LlmConfig.builder()
            .id(config.getId())
            .provider(config.getProvider())
            .url(config.getUrl())
            .models(config.getModels())
            .temperature(config.getTemperature())
            .maxTokens(config.getMaxTokens())
            .timeoutMs(config.getTimeoutMs())
            .isActive(config.isActive())
            .authConfig(decrypted)
            .additionalConfig(config.getAdditionalConfig())
            .createdAt(config.getCreatedAt())
            .updatedAt(config.getUpdatedAt())
            .build();
    }

    /** Decrypts a single field value; returns the original value unchanged if it is null or decryption fails. */
    private static String tryDecrypt(String value) {
        if (value == null || value.isBlank()) return value;
        try {
            return EncryptionUtils.decrypt(value);
        } catch (Exception e) {
            // Value was not encrypted (e.g. already plaintext) — return as-is
            return value;
        }
    }
}
