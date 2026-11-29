package com.causa.infrastructure.persistence.mappers;

import com.causa.common.utils.JsonUtils;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterDatasource.Endpoint;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.domain.ClusterWorkload.Container;
import com.causa.infrastructure.persistence.entity.ClusterDatasourceEntity;
import com.causa.infrastructure.persistence.entity.ClusterNamespaceEntity;
import com.causa.infrastructure.persistence.entity.ClusterWorkloadEntity;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jboss.logging.Logger;

import java.util.List;

/**
 * Cluster Inventory Entity Mapper
 *
 * <p>Bi-directional mapping between the cluster inventory domain models
 * ({@link ClusterNamespace}, {@link ClusterWorkload}, {@link ClusterDatasource}) and their JPA entities.
 *
 * <p>JSONB columns:
 * <pre>
 *   labels       ← Map&lt;String,String&gt;   (always a JSON object, {} when empty)
 *   containers   ← List&lt;Container&gt;      (always a JSON array,  [] when empty)
 *   pod_names    ← List&lt;String&gt;         (always a JSON array,  [] when empty)
 *   endpoint     ← Endpoint             (nullable — SQL NULL when absent)
 * </pre>
 *
 * <p>{@code last_seen_at} is owned by the database. It is read back into the domain model, but is never
 * written from the entity (the column is {@code insertable = false, updatable = false}); the repository's
 * upsert sets it with {@code clock_timestamp()}.
 *
 * <p>Structural conversion only. A JSONB value that cannot be deserialised (unexpected schema) is logged
 * and replaced by an empty value rather than failing the whole read, matching the other entity mappers.
 *
 * @since 0.0.8
 */
public final class ClusterInventoryEntityMapper {

    private static final Logger LOG = Logger.getLogger(ClusterInventoryEntityMapper.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<Container>> CONTAINERS_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<String>> STRINGS_TYPE = new TypeReference<>() {};

    private ClusterInventoryEntityMapper() {}

    // -------------------------------------------------------------------------
    // Namespace
    // -------------------------------------------------------------------------

    /**
     * Converts a {@link ClusterNamespace} to its entity. The {@code id} is copied as-is — the repository
     * assigns it via {@link com.causa.common.utils.IdUtils#generateClusterNamespaceId()} on insert.
     */
    public static ClusterNamespaceEntity toEntity(ClusterNamespace domain) {
        if (domain == null) return null;

        ClusterNamespaceEntity entity = new ClusterNamespaceEntity();
        entity.setId(domain.id());
        entity.setName(domain.name());
        entity.setStatus(domain.status());
        entity.setCategory(domain.category());
        entity.setK8sCreatedAt(domain.k8sCreatedAt());
        entity.setLabels(JsonUtils.mapToJsonNode(domain.labels()));
        entity.setLastSeenAt(domain.lastSeenAt());
        entity.createdAt = domain.createdAt();
        entity.updatedAt = domain.updatedAt();
        return entity;
    }

    public static ClusterNamespace toDomain(ClusterNamespaceEntity entity) {
        if (entity == null) return null;

        return new ClusterNamespace(
            entity.getId(),
            entity.getName(),
            entity.getStatus(),
            entity.getCategory(),
            entity.getK8sCreatedAt(),
            JsonUtils.jsonNodeToMap(entity.getLabels()),
            entity.getLastSeenAt(),
            entity.createdAt,
            entity.updatedAt
        );
    }

    // -------------------------------------------------------------------------
    // Workload
    // -------------------------------------------------------------------------

    /**
     * Converts a {@link ClusterWorkload} to its entity. The {@code id} is copied as-is — the repository
     * assigns it via {@link com.causa.common.utils.IdUtils#generateClusterWorkloadId()} on insert.
     */
    public static ClusterWorkloadEntity toEntity(ClusterWorkload domain) {
        if (domain == null) return null;

        ClusterWorkloadEntity entity = new ClusterWorkloadEntity();
        entity.setId(domain.id());
        entity.setNamespace(domain.namespace());
        entity.setName(domain.name());
        entity.setKind(domain.kind());
        entity.setApiGroup(domain.apiGroup());
        entity.setStatus(domain.status());
        entity.setDesiredReplicas(domain.desiredReplicas());
        entity.setReadyReplicas(domain.readyReplicas());
        entity.setAvailableReplicas(domain.availableReplicas());
        entity.setK8sCreatedAt(domain.k8sCreatedAt());
        entity.setLabels(JsonUtils.mapToJsonNode(domain.labels()));
        entity.setContainers(MAPPER.valueToTree(domain.containers()));
        entity.setPodNames(MAPPER.valueToTree(domain.podNames()));
        entity.setLastSeenAt(domain.lastSeenAt());
        entity.createdAt = domain.createdAt();
        entity.updatedAt = domain.updatedAt();
        return entity;
    }

    public static ClusterWorkload toDomain(ClusterWorkloadEntity entity) {
        if (entity == null) return null;

        return new ClusterWorkload(
            entity.getId(),
            entity.getNamespace(),
            entity.getName(),
            entity.getKind(),
            entity.getApiGroup(),
            entity.getStatus(),
            entity.getDesiredReplicas(),
            entity.getReadyReplicas(),
            entity.getAvailableReplicas(),
            entity.getK8sCreatedAt(),
            JsonUtils.jsonNodeToMap(entity.getLabels()),
            readList(entity.getContainers(), CONTAINERS_TYPE, "containers"),
            readList(entity.getPodNames(), STRINGS_TYPE, "pod_names"),
            entity.getLastSeenAt(),
            entity.createdAt,
            entity.updatedAt
        );
    }

    // -------------------------------------------------------------------------
    // Datasource
    // -------------------------------------------------------------------------

    /**
     * Converts a {@link ClusterDatasource} to its entity. The {@code id} is copied as-is — the repository
     * assigns it via {@link com.causa.common.utils.IdUtils#generateClusterDatasourceId()} on insert.
     */
    public static ClusterDatasourceEntity toEntity(ClusterDatasource domain) {
        if (domain == null) return null;

        ClusterDatasourceEntity entity = new ClusterDatasourceEntity();
        entity.setId(domain.id());
        entity.setNamespace(domain.namespace());
        entity.setName(domain.name());
        entity.setType(domain.type());
        entity.setStatus(domain.status());
        entity.setProvider(domain.provider());
        entity.setEndpoint(domain.endpoint() != null ? MAPPER.valueToTree(domain.endpoint()) : null);
        entity.setLabels(JsonUtils.mapToJsonNode(domain.labels()));
        entity.setK8sCreatedAt(domain.k8sCreatedAt());
        entity.setLastSeenAt(domain.lastSeenAt());
        entity.createdAt = domain.createdAt();
        entity.updatedAt = domain.updatedAt();
        return entity;
    }

    public static ClusterDatasource toDomain(ClusterDatasourceEntity entity) {
        if (entity == null) return null;

        return new ClusterDatasource(
            entity.getId(),
            entity.getNamespace(),
            entity.getName(),
            entity.getType(),
            entity.getStatus(),
            entity.getProvider(),
            readEndpoint(entity.getEndpoint()),
            JsonUtils.jsonNodeToMap(entity.getLabels()),
            entity.getK8sCreatedAt(),
            entity.getLastSeenAt(),
            entity.createdAt,
            entity.updatedAt
        );
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private static <T> List<T> readList(JsonNode node, TypeReference<List<T>> type, String column) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        try {
            return MAPPER.convertValue(node, type);
        } catch (IllegalArgumentException e) {
            LOG.warnf("Failed to deserialise %s for cluster workload — returning empty list. Error: %s",
                column, e.getMessage());
            return List.of();
        }
    }

    private static Endpoint readEndpoint(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return MAPPER.treeToValue(node, Endpoint.class);
        } catch (Exception e) {
            LOG.warnf("Failed to deserialise endpoint for cluster datasource — returning null. Error: %s",
                e.getMessage());
            return null;
        }
    }
}
