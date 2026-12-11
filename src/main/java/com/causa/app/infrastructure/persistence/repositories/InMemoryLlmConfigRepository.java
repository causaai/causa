package com.causa.app.infrastructure.persistence.repositories;

import com.causa.app.core.domain.LlmConfig;
import com.causa.app.core.ports.LlmConfigRepository;

import jakarta.enterprise.context.ApplicationScoped;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps LLM provider configs in a map in the app's memory.
 *
 * <p>Nothing is written to disk. Everything saved through the API is lost when the app restarts,
 * and each running copy of the app has its own separate data.
 * One entry per provider, keyed by the upper-case provider name.
 */
@ApplicationScoped
public class InMemoryLlmConfigRepository implements LlmConfigRepository {

    private static final String ID_PREFIX = "llm_cnf_";
    private static final String ID_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final int ID_RANDOM_LENGTH = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, LlmConfig> store = new ConcurrentHashMap<>();

    @Override
    public List<LlmConfig> findAll() {
        List<LlmConfig> all = new ArrayList<>(store.values());
        all.sort(Comparator.comparing(c -> c.getProvider().name()));
        return List.copyOf(all);
    }

    @Override
    public Optional<LlmConfig> findByProvider(String provider) {
        return Optional.ofNullable(store.get(key(provider)));
    }

    @Override
    public Optional<LlmConfig> findActive() {
        return store.values().stream().filter(LlmConfig::isActive).findFirst();
    }

    @Override
    public LlmConfig save(LlmConfig config) {
        String key = config.getProvider().name();
        OffsetDateTime now = OffsetDateTime.now();
        return store.compute(key, (k, existing) -> {
            LlmConfig.Builder builder = config.toBuilder().updatedAt(now);
            if (existing == null) {
                return builder.id(newId()).createdAt(now).build();
            }
            return builder.id(existing.getId()).createdAt(existing.getCreatedAt()).build();
        });
    }

    @Override
    public void deactivateAll() {
        OffsetDateTime now = OffsetDateTime.now();
        store.replaceAll((k, c) -> c.isActive() ? c.toBuilder().isActive(false).updatedAt(now).build() : c);
    }

    @Override
    public boolean deleteByProvider(String provider) {
        return store.remove(key(provider)) != null;
    }

    private static String key(String provider) {
        return provider.toUpperCase();
    }

    private static String newId() {
        StringBuilder sb = new StringBuilder(ID_PREFIX);
        for (int i = 0; i < ID_RANDOM_LENGTH; i++) {
            sb.append(ID_CHARS.charAt(RANDOM.nextInt(ID_CHARS.length())));
        }
        return sb.toString();
    }
}
