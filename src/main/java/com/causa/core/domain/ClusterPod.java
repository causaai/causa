package com.causa.core.domain;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Cluster pod domain model — mirrors the {@code cluster_pods} table.
 *
 * <p>Natural key: {@code (namespace, name)}.
 *
 * @param id           generated ID ({@code pod_*}); {@code null} until persisted
 * @param namespace    namespace name
 * @param name         pod name
 * @param workloadId   ID of the owning workload; {@code null} for standalone pods or until the workload is discovered
 * @param status       pod status, e.g. Running, Pending
 * @param nodeName     node the pod is scheduled on; may be {@code null}
 * @param podIp        pod IP; may be {@code null}
 * @param hostIp       host IP; may be {@code null}
 * @param qosClass     QoS class; may be {@code null}
 * @param containers   container details (never {@code null})
 * @param labels       pod labels (never {@code null})
 * @param k8sCreatedAt creationTimestamp from the cluster; may be {@code null}
 * @param startTime    time the pod started; may be {@code null}
 * @param lastSeenAt   last time the resource was observed; may be {@code null} before persistence
 * @param createdAt    cache row creation time; may be {@code null} before persistence
 * @param updatedAt    cache row update time; may be {@code null} before persistence
 *
 * @since 0.0.8
 */
public record ClusterPod(
        String id,
        String namespace,
        String name,
        String workloadId,
        String status,
        String nodeName,
        String podIp,
        String hostIp,
        String qosClass,
        List<Container> containers,
        Map<String, String> labels,
        OffsetDateTime k8sCreatedAt,
        OffsetDateTime startTime,
        OffsetDateTime lastSeenAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public ClusterPod {
        Objects.requireNonNull(namespace, "namespace cannot be null");
        Objects.requireNonNull(name, "name cannot be null");
        Objects.requireNonNull(status, "status cannot be null");
        containers = containers == null ? List.of() : List.copyOf(containers);
        labels     = labels == null ? Map.of() : Map.copyOf(labels);
    }

    /**
     * Container details stored in the {@code containers} JSONB column.
     *
     * @param name              container name
     * @param image             container image
     * @param ready             readiness
     * @param restartCount      restarts reported by the pod status (non-negative)
     * @param state             container state, e.g. Running, Waiting
     * @param resourcesRequests resource requests (never {@code null})
     * @param resourcesLimits   resource limits (never {@code null})
     */
    public record Container(
            String name,
            String image,
            boolean ready,
            int restartCount,
            String state,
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
