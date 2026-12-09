package com.causa.app.core.ports;

import com.causa.app.core.domain.LlmConfig;
import com.causa.app.core.services.LlmConfigService;
import com.causa.app.infrastructure.persistence.repositories.InMemoryLlmConfigRepository;

import java.util.List;
import java.util.Optional;

/**
 * Where LLM provider configs are stored.
 *
 * <p>Today the only implementation keeps them in memory ({@link InMemoryLlmConfigRepository}).
 * A database-backed implementation can replace it later without changing the service or the REST resource.
 *
 * <p>The "only one active provider" rule is not enforced here. {@link LlmConfigService} calls
 * {@link #deactivateAll()} before saving a config that should be active.
 */
public interface LlmConfigRepository {

    /** Returns all LLM provider configs. */
    List<LlmConfig> findAll();

    /** Returns the config for the given provider name (case-insensitive), or empty if none. */
    Optional<LlmConfig> findByProvider(String provider);

    /** Returns the currently active provider config, or empty if none is active. */
    Optional<LlmConfig> findActive();

    /** Saves a new or updated config. An existing provider keeps its id and creation time. */
    LlmConfig save(LlmConfig config);

    /** Marks every stored config as not active. */
    void deactivateAll();

    /**
     * Deletes the config for the given provider.
     *
     * @return true if one was deleted, false if none existed
     */
    boolean deleteByProvider(String provider);
}
