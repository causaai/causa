package com.causa.app.core.ports;

import com.causa.app.core.domain.Alert;

import java.util.Optional;

/**
 * Alert repository port for storing and finding alerts linked to diagnostics.
 */
public interface AlertRepository {

    Alert save(Alert alert);

    Optional<Alert> findById(String alertId);
}
