package com.causa.app.infrastructure.persistence.repositories;

import com.causa.app.core.domain.Alert;
import com.causa.app.core.ports.AlertRepository;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory implementation of {@link AlertRepository}.
 *
 * <p>Data is held in memory only, lost on restart, and not shared between running copies.
 */
@ApplicationScoped
public class InMemoryAlertRepository implements AlertRepository {

    private final Map<String, Alert> store = new ConcurrentHashMap<>();

    @Override
    public Alert save(Alert alert) {
        Objects.requireNonNull(alert, "alert cannot be null");
        store.put(alert.getAlertId(), alert);
        return alert;
    }

    @Override
    public Optional<Alert> findById(String alertId) {
        if (alertId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(store.get(alertId));
    }

    /**
     * Clears all alerts from memory. Intended for test resets.
     */
    public void deleteAll() {
        store.clear();
    }
}
