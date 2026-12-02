package com.causa.core.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;

/**
 * Cluster namespace domain model — mirrors the {@code cluster_namespaces} table.
 *
 * @param id          generated ID ({@code clu_nsp_*}); {@code null} until persisted
 * @param name        namespace name (natural key)
 * @param status      e.g. Active, Terminating
 * @param category    Application, Observability, Causa Control Plane, OpenShift System or System
 * @param k8sCreatedAt creationTimestamp from the cluster; may be {@code null}
 * @param labels      namespace labels (never {@code null})
 * @param lastSeenAt  last time the resource was observed in the cluster; may be {@code null} before persistence
 * @param createdAt   cache row creation time; may be {@code null} before persistence
 * @param updatedAt   cache row update time; may be {@code null} before persistence
 *
 * @since 0.0.8
 */
public record ClusterNamespace(
        String id,
        String name,
        String status,
        String category,
        OffsetDateTime k8sCreatedAt,
        Map<String, String> labels,
        OffsetDateTime lastSeenAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public ClusterNamespace {
        Objects.requireNonNull(name, "name cannot be null");
        Objects.requireNonNull(status, "status cannot be null");
        Objects.requireNonNull(category, "category cannot be null");
        labels = labels == null ? Map.of() : Map.copyOf(labels);
    }
}
