package com.causa.app.core.services.impl;

import com.causa.app.api.dto.request.LlmConfigRequest;
import com.causa.app.api.validators.ConfigRequestValidator;
import com.causa.app.common.constants.ConfigConstants;
import com.causa.app.common.constants.ConfigConstants.LlmProvider;
import com.causa.app.common.exceptions.ConfigException;
import com.causa.app.common.logging.CausaLogger;
import com.causa.app.common.utils.EncryptionUtils;
import com.causa.app.config.LlmConfigCache;
import com.causa.app.core.domain.AuthConfig;
import com.causa.app.core.domain.LlmConfig;
import com.causa.app.core.ports.LlmConfigRepository;
import com.causa.app.core.services.LlmConfigService;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * LLM config service implementation.
 *
 * <p>Write path: validate → encrypt sensitive auth fields → repository upsert.
 * If {@code isActive=true}, all other providers are deactivated.
 * Delete is blocked if the provider is currently active.
 * Read path: repository fetch → mask sensitive auth fields as {@code ********}.
 *
 * <p>Writes ({@link #upsert} and {@link #delete}) run under {@link #writeLock}. In {@code mvp_demo}
 * the {@code @Transactional} annotation and the partial unique index {@code uq_llm_configs_single_active}
 * kept "only one active provider" true under concurrent requests. The in-memory repository has neither,
 * so the lock keeps deactivate-then-save atomic. Reads do not take the lock.
 *
 * @since 0.0.4
 */
@ApplicationScoped
public class LlmConfigServiceImpl implements LlmConfigService {

    private static final CausaLogger log = CausaLogger.getLogger(LlmConfigServiceImpl.class);

    private final LlmConfigRepository repository;
    private final LlmConfigCache cache;
    private final ConfigRequestValidator validator;

    /** Serialises writes so deactivate-then-save cannot interleave. Held only for in-memory work. */
    private final ReentrantLock writeLock = new ReentrantLock();

    @Inject
    public LlmConfigServiceImpl(LlmConfigRepository repository,
                                LlmConfigCache cache,
                                ConfigRequestValidator validator) {
        this.repository = repository;
        this.cache      = cache;
        this.validator  = validator;
    }

    @Override
    public List<LlmConfig> listAll() {
        return cache.getAll().stream()
            .map(this::maskSensitiveFields)
            .toList();
    }

    @Override
    public LlmConfig getByProvider(String provider) {
        // Single-provider lookup still goes to DB — not worth caching per-provider lookup
        return repository.findByProvider(provider.toUpperCase())
            .map(this::maskSensitiveFields)
            .orElseThrow(() -> new ConfigException(
                "No LLM config found for provider: " + provider, "NOT_FOUND"));
    }

    @Override
    public Optional<LlmConfig> getActive() {
        return cache.getActive().map(this::maskSensitiveFields);
    }

    @Override
    public LlmConfig upsert(String providerStr, LlmConfigRequest request) {
        LlmProvider provider;
        try {
            provider = LlmProvider.valueOf(providerStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ConfigException("Unknown LLM provider: " + providerStr, "UNKNOWN_PROVIDER");
        }

        String authType = request.getAuthConfig() != null && request.getAuthConfig().authType() != null
            ? request.getAuthConfig().authType().toUpperCase()
            : null;
        if (authType == null) {
            throw new ConfigException("auth_config.authType is required for LLM config", "VALIDATION_ERROR");
        }

        validator.validateLlm(authType, request);

        AuthConfig encrypted = encryptSensitiveFields(authType, request.getAuthConfig());

        LlmConfig saved;
        writeLock.lock();
        try {
            // mvp_demo's @Transactional rolled back deactivateAll() if save() failed.
            // Without it, remember the active config so it can be put back on failure.
            LlmConfig previousActive = null;
            if (Boolean.TRUE.equals(request.getIsActive())) {
                previousActive = repository.findActive().orElse(null);
                repository.deactivateAll();
            }

            LlmConfig toSave = LlmConfig.builder()
                .id("NEW")                  // repository replaces this with a generated ID on insert
                .provider(provider)
                .url(request.getUrl())
                .models(request.getModels())
                .temperature(request.getTemperature())
                .maxTokens(request.getMaxTokens())
                .timeoutMs(request.getTimeoutMs())
                .isActive(Boolean.TRUE.equals(request.getIsActive()))
                .authConfig(encrypted)
                .additionalConfig(request.getAdditionalConfig())
                .build();

            try {
                saved = repository.save(toSave);
            } catch (RuntimeException e) {
                if (previousActive != null) {
                    repository.save(previousActive);
                }
                throw e;
            }

            // Refresh cache immediately so subsequent reads (e.g. listAll, getActive) are consistent
            cache.refresh();
        } finally {
            writeLock.unlock();
        }

        log.info("LLM config upserted")
            .field("provider", provider)
            .field("authType", authType)
            .field("isActive", saved.isActive())
            .log();

        return maskSensitiveFields(saved);
    }

    @Override
    public void delete(String provider) {
        writeLock.lock();
        try {
            doDelete(provider);
        } finally {
            writeLock.unlock();
        }
    }

    private void doDelete(String provider) {
        String providerKey = provider.toUpperCase();
        LlmConfig existing = repository.findByProvider(providerKey)
            .orElseThrow(() -> new ConfigException(
                "No LLM config found for provider: " + provider, "NOT_FOUND"));

        if (existing.isActive()) {
            throw new ConfigException(
                "Cannot delete the currently active LLM provider: " + provider
                + ". Activate another provider first.", "CONFLICT");
        }

        repository.deleteByProvider(providerKey);

        // Refresh cache immediately so subsequent reads reflect the deletion
        cache.refresh();

        log.info("LLM config deleted")
            .field("provider", provider)
            .log();
    }

    // -------------------------------------------------------------------------
    // Encrypt / mask
    // -------------------------------------------------------------------------

    private AuthConfig encryptSensitiveFields(String authType, AuthConfig auth) {
        if (auth == null) return null;
        Set<String> sensitive = ConfigConstants.SENSITIVE_AUTH_FIELDS.getOrDefault(authType, Set.of());
        if (sensitive.isEmpty()) return auth;

        return new AuthConfig(
            auth.authType(),
            sensitive.contains("apiKey")          && auth.apiKey()          != null ? EncryptionUtils.encrypt(auth.apiKey())          : auth.apiKey(),
            sensitive.contains("appKey")          && auth.appKey()          != null ? EncryptionUtils.encrypt(auth.appKey())          : auth.appKey(),
            sensitive.contains("token")           && auth.token()           != null ? EncryptionUtils.encrypt(auth.token())           : auth.token(),
            sensitive.contains("credentialsJson") && auth.credentialsJson() != null ? EncryptionUtils.encrypt(auth.credentialsJson()) : auth.credentialsJson(),
            encryptHeaders(sensitive, auth.headers()),
            auth.username(),
            sensitive.contains("password")        && auth.password()        != null ? EncryptionUtils.encrypt(auth.password())        : auth.password()
        );
    }

    private Map<String, String> encryptHeaders(Set<String> sensitive, Map<String, String> headers) {
        if (!sensitive.contains("headers") || headers == null || headers.isEmpty()) return headers;
        return headers.entrySet().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, e -> EncryptionUtils.encrypt(e.getValue())));
    }

    private LlmConfig maskSensitiveFields(LlmConfig config) {
        String authType = config.getAuthConfig() != null ? config.getAuthConfig().authType() : null;
        Set<String> sensitive = authType != null
            ? ConfigConstants.SENSITIVE_AUTH_FIELDS.getOrDefault(authType.toUpperCase(), Set.of())
            : Set.of();
        if (sensitive.isEmpty()) return config;

        AuthConfig masked = maskAuth(sensitive, config.getAuthConfig());
        return LlmConfig.builder()
            .id(config.getId())
            .provider(config.getProvider())
            .url(config.getUrl())
            .models(config.getModels())
            .temperature(config.getTemperature())
            .maxTokens(config.getMaxTokens())
            .timeoutMs(config.getTimeoutMs())
            .isActive(config.isActive())
            .authConfig(masked)
            .additionalConfig(config.getAdditionalConfig())
            .createdAt(config.getCreatedAt())
            .updatedAt(config.getUpdatedAt())
            .build();
    }

    private AuthConfig maskAuth(Set<String> sensitive, AuthConfig auth) {
        if (auth == null) return null;
        String mask = ConfigConstants.MASKED_VALUE;
        return new AuthConfig(
            auth.authType(),
            sensitive.contains("apiKey")          && auth.apiKey()          != null ? mask : auth.apiKey(),
            sensitive.contains("appKey")          && auth.appKey()          != null ? mask : auth.appKey(),
            sensitive.contains("token")           && auth.token()           != null ? mask : auth.token(),
            sensitive.contains("credentialsJson") && auth.credentialsJson() != null ? mask : auth.credentialsJson(),
            sensitive.contains("headers")         && auth.headers()         != null ? maskHeaders(auth.headers()) : auth.headers(),
            auth.username(),
            sensitive.contains("password")        && auth.password()        != null ? mask : auth.password()
        );
    }

    private Map<String, String> maskHeaders(Map<String, String> headers) {
        return headers.entrySet().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, e -> ConfigConstants.MASKED_VALUE));
    }
}
