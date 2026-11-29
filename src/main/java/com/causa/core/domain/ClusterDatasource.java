package com.causa.core.domain;

import com.causa.core.domain.ClusterEnums.DatasourceType;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;

/**
 * Cluster datasource domain model — mirrors the {@code cluster_datasources} table.
 *
 * <p>Natural key: {@code (namespace, type, name)}.
 *
 * @param id           generated ID ({@code clu_dts_*}); {@code null} until persisted
 * @param namespace    namespace name
 * @param name         datasource name
 * @param type         datasource type
 * @param status       datasource status
 * @param provider     provider label; may be {@code null}
 * @param endpoint     in-cluster endpoint; may be {@code null}
 * @param labels       resource labels (never {@code null})
 * @param k8sCreatedAt creationTimestamp from the cluster; may be {@code null}
 * @param lastSeenAt   last time the resource was observed; may be {@code null} before persistence
 * @param createdAt    cache row creation time; may be {@code null} before persistence
 * @param updatedAt    cache row update time; may be {@code null} before persistence
 *
 * @since 0.0.8
 */
public record ClusterDatasource(
        String id,
        String namespace,
        String name,
        DatasourceType type,
        String status,
        String provider,
        Endpoint endpoint,
        Map<String, String> labels,
        OffsetDateTime k8sCreatedAt,
        OffsetDateTime lastSeenAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public ClusterDatasource {
        Objects.requireNonNull(namespace, "namespace cannot be null");
        Objects.requireNonNull(name, "name cannot be null");
        Objects.requireNonNull(type, "type cannot be null");
        Objects.requireNonNull(status, "status cannot be null");
        labels = labels == null ? Map.of() : Map.copyOf(labels);
    }

    /**
     * Endpoint details stored in the {@code endpoint} JSONB column.
     *
     * @param serviceName service name
     * @param namespace   service namespace
     * @param port        service port
     * @param protocol    protocol
     * @param clusterIp   cluster IP
     * @param nodePort    node port, if any
     * @param url         internal URL, e.g. {@code http://svc.ns.svc:9090}
     */
    public record Endpoint(
            String serviceName,
            String namespace,
            Integer port,
            String protocol,
            String clusterIp,
            Integer nodePort,
            String url
    ) {}
}
