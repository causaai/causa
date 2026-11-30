package com.causa.core.domain;

import com.causa.core.domain.ClusterEnums.WorkloadType;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Cluster workload domain model — mirrors the {@code cluster_workloads} table.
 *
 * <p>Natural key: {@code (namespace, kind, apiGroup, name)}.
 *
 * @param id                generated ID ({@code clu_wkl_*}); {@code null} until persisted
 * @param namespace         namespace name
 * @param name              workload name
 * @param kind              workload kind
 * @param apiGroup          API group; empty string for the core group (never {@code null}). Derived from
 *                          {@code kind} when {@code null}; an explicit value must equal {@code kind}'s group
 * @param status            derived status, e.g. Healthy, Degraded, Running
 * @param desiredReplicas   desired replica count (non-negative)
 * @param readyReplicas     ready replica count (non-negative)
 * @param availableReplicas available replica count (non-negative)
 * @param k8sCreatedAt      creationTimestamp from the cluster; may be {@code null}
 * @param labels            workload labels (never {@code null})
 * @param containers        container details (never {@code null})
 * @param podNames          names of correlated pods (never {@code null})
 * @param lastSeenAt       last time the resource was observed; may be {@code null} before persistence
 * @param createdAt         cache row creation time; may be {@code null} before persistence
 * @param updatedAt         cache row update time; may be {@code null} before persistence
 *
 * @since 0.0.8
 */
public record ClusterWorkload(
        String id,
        String namespace,
        String name,
        WorkloadType kind,
        String apiGroup,
        String status,
        int desiredReplicas,
        int readyReplicas,
        int availableReplicas,
        OffsetDateTime k8sCreatedAt,
        Map<String, String> labels,
        List<Container> containers,
        List<String> podNames,
        OffsetDateTime lastSeenAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public ClusterWorkload {
        Objects.requireNonNull(namespace, "namespace cannot be null");
        Objects.requireNonNull(name, "name cannot be null");
        Objects.requireNonNull(kind, "kind cannot be null");
        Objects.requireNonNull(status, "status cannot be null");
        if (apiGroup == null) {
            apiGroup = kind.getApiGroup();
        } else if (!apiGroup.equals(kind.getApiGroup())) {
            throw new IllegalArgumentException(
                "apiGroup '" + apiGroup + "' does not match kind " + kind + " (expected '" + kind.getApiGroup() + "')");
        }
        requireNonNegative(desiredReplicas, "desiredReplicas");
        requireNonNegative(readyReplicas, "readyReplicas");
        requireNonNegative(availableReplicas, "availableReplicas");
        labels     = labels == null ? Map.of() : Map.copyOf(labels);
        containers = containers == null ? List.of() : List.copyOf(containers);
        podNames   = podNames == null ? List.of() : List.copyOf(podNames);
    }

    private static void requireNonNegative(int value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " cannot be negative: " + value);
        }
    }

    /**
     * Container details stored in the {@code containers} JSONB column.
     *
     * @param name              container name
     * @param image             container image
     * @param ready             readiness
     * @param restartCount      restarts reported by the pod status (non-negative)
     * @param resourcesRequests resource requests (never {@code null})
     * @param resourcesLimits   resource limits (never {@code null})
     */
    public record Container(
            String name,
            String image,
            boolean ready,
            int restartCount,
            Map<String, String> resourcesRequests,
            Map<String, String> resourcesLimits
    ) {
        public Container {
            if (restartCount < 0) {
                throw new IllegalArgumentException("restartCount cannot be negative: " + restartCount);
            }
            resourcesRequests = resourcesRequests == null ? Map.of() : Map.copyOf(resourcesRequests);
            resourcesLimits   = resourcesLimits == null ? Map.of() : Map.copyOf(resourcesLimits);
        }
    }
}
