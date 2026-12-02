package com.causa.infrastructure.persistence.repositories;

import com.causa.common.utils.IdUtils;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.ports.ClusterInventoryRepository;
import com.causa.infrastructure.persistence.entity.ClusterDatasourceEntity;
import com.causa.infrastructure.persistence.entity.ClusterNamespaceEntity;
import com.causa.infrastructure.persistence.entity.ClusterWorkloadEntity;
import com.causa.infrastructure.persistence.mappers.ClusterInventoryEntityMapper;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Panache implementation of {@link ClusterInventoryRepository}.
 *
 * <p>Upserts are HQL {@code insert ... on conflict ... do update} statements that set
 * {@code lastSeenAt = clock_timestamp()}. Rows are sorted by natural key so concurrent bulk upserts
 * lock rows in the same order.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class ClusterInventoryRepositoryImpl implements ClusterInventoryRepository {

    private static final String UPSERT_NAMESPACE = """
        insert into ClusterNamespaceEntity (id, name, status, category, k8sCreatedAt, labels)
        values (:id, :name, :status, :category, :k8sCreatedAt, :labels)
        on conflict (name) do update set
            status       = excluded.status,
            category     = excluded.category,
            k8sCreatedAt = excluded.k8sCreatedAt,
            labels       = excluded.labels,
            lastSeenAt   = function('clock_timestamp')
        """;

    private static final String UPSERT_WORKLOAD = """
        insert into ClusterWorkloadEntity (id, namespace, name, kind, apiGroup, status, desiredReplicas,
                                           readyReplicas, availableReplicas, k8sCreatedAt, labels,
                                           containers, podNames)
        values (:id, :namespace, :name, :kind, :apiGroup, :status, :desiredReplicas,
                :readyReplicas, :availableReplicas, :k8sCreatedAt, :labels, :containers, :podNames)
        on conflict (namespace, kind, apiGroup, name) do update set
            status            = excluded.status,
            desiredReplicas   = excluded.desiredReplicas,
            readyReplicas     = excluded.readyReplicas,
            availableReplicas = excluded.availableReplicas,
            k8sCreatedAt      = excluded.k8sCreatedAt,
            labels            = excluded.labels,
            containers        = excluded.containers,
            podNames          = excluded.podNames,
            lastSeenAt        = function('clock_timestamp')
        """;

    private static final String UPSERT_DATASOURCE = """
        insert into ClusterDatasourceEntity (id, namespace, name, type, status, provider, endpoint, labels,
                                             k8sCreatedAt)
        values (:id, :namespace, :name, :type, :status, :provider, :endpoint, :labels, :k8sCreatedAt)
        on conflict (namespace, type, name) do update set
            status       = excluded.status,
            provider     = excluded.provider,
            endpoint     = excluded.endpoint,
            labels       = excluded.labels,
            k8sCreatedAt = excluded.k8sCreatedAt,
            lastSeenAt   = function('clock_timestamp')
        """;

    private static final Comparator<ClusterNamespace> NAMESPACE_ORDER =
        Comparator.comparing(ClusterNamespace::name);
    private static final Comparator<ClusterWorkload> WORKLOAD_ORDER =
        Comparator.comparing(ClusterWorkload::namespace)
            .thenComparing(ClusterWorkload::kind)
            .thenComparing(ClusterWorkload::name);
    private static final Comparator<ClusterDatasource> DATASOURCE_ORDER =
        Comparator.comparing(ClusterDatasource::namespace)
            .thenComparing(ClusterDatasource::type)
            .thenComparing(ClusterDatasource::name);

    @Inject
    EntityManager em;

    @Override
    @Transactional
    public void upsertNamespace(ClusterNamespace namespace) {
        upsertNamespaces(List.of(Objects.requireNonNull(namespace, "namespace cannot be null")));
    }

    @Override
    @Transactional
    public void upsertNamespaces(Collection<ClusterNamespace> namespaces) {
        if (namespaces == null || namespaces.isEmpty()) {
            return;
        }
        namespaces.stream().sorted(NAMESPACE_ORDER).forEach(ns -> {
            ClusterNamespaceEntity e = ClusterInventoryEntityMapper.toEntity(ns);
            em.createQuery(UPSERT_NAMESPACE)
                .setParameter("id", idOrGenerate(e.getId(), IdUtils.generateClusterNamespaceId()))
                .setParameter("name", e.getName())
                .setParameter("status", e.getStatus())
                .setParameter("category", e.getCategory())
                .setParameter("k8sCreatedAt", e.getK8sCreatedAt())
                .setParameter("labels", e.getLabels())
                .executeUpdate();
        });
    }

    @Override
    @Transactional
    public void upsertWorkload(ClusterWorkload workload) {
        upsertWorkloads(List.of(Objects.requireNonNull(workload, "workload cannot be null")));
    }

    @Override
    @Transactional
    public void upsertWorkloads(Collection<ClusterWorkload> workloads) {
        if (workloads == null || workloads.isEmpty()) {
            return;
        }
        workloads.stream().sorted(WORKLOAD_ORDER).forEach(w -> {
            ClusterWorkloadEntity e = ClusterInventoryEntityMapper.toEntity(w);
            em.createQuery(UPSERT_WORKLOAD)
                .setParameter("id", idOrGenerate(e.getId(), IdUtils.generateClusterWorkloadId()))
                .setParameter("namespace", e.getNamespace())
                .setParameter("name", e.getName())
                .setParameter("kind", e.getKind())
                .setParameter("apiGroup", e.getApiGroup())
                .setParameter("status", e.getStatus())
                .setParameter("desiredReplicas", e.getDesiredReplicas())
                .setParameter("readyReplicas", e.getReadyReplicas())
                .setParameter("availableReplicas", e.getAvailableReplicas())
                .setParameter("k8sCreatedAt", e.getK8sCreatedAt())
                .setParameter("labels", e.getLabels())
                .setParameter("containers", e.getContainers())
                .setParameter("podNames", e.getPodNames())
                .executeUpdate();
        });
    }

    @Override
    @Transactional
    public void upsertDatasource(ClusterDatasource datasource) {
        upsertDatasources(List.of(Objects.requireNonNull(datasource, "datasource cannot be null")));
    }

    @Override
    @Transactional
    public void upsertDatasources(Collection<ClusterDatasource> datasources) {
        if (datasources == null || datasources.isEmpty()) {
            return;
        }
        datasources.stream().sorted(DATASOURCE_ORDER).forEach(d -> {
            ClusterDatasourceEntity e = ClusterInventoryEntityMapper.toEntity(d);
            em.createQuery(UPSERT_DATASOURCE)
                .setParameter("id", idOrGenerate(e.getId(), IdUtils.generateClusterDatasourceId()))
                .setParameter("namespace", e.getNamespace())
                .setParameter("name", e.getName())
                .setParameter("type", e.getType())
                .setParameter("status", e.getStatus())
                .setParameter("provider", e.getProvider())
                .setParameter("endpoint", e.getEndpoint())
                .setParameter("labels", e.getLabels())
                .setParameter("k8sCreatedAt", e.getK8sCreatedAt())
                .executeUpdate();
        });
    }

    @Override
    @Transactional
    public boolean deleteNamespace(String name) {
        return ClusterNamespaceEntity.delete("name", name) > 0;
    }

    @Override
    @Transactional
    public boolean deleteWorkload(String namespace, WorkloadType kind, String name) {
        Objects.requireNonNull(kind, "kind cannot be null");
        return ClusterWorkloadEntity.delete(
            "namespace = ?1 and kind = ?2 and apiGroup = ?3 and name = ?4",
            namespace, kind, kind.getApiGroup(), name) > 0;
    }

    @Override
    @Transactional
    public boolean deleteDatasource(String namespace, DatasourceType type, String name) {
        return ClusterDatasourceEntity.delete(
            "namespace = ?1 and type = ?2 and name = ?3", namespace, type, name) > 0;
    }

    @Override
    @Transactional
    public List<ClusterNamespace> findNamespaces() {
        return ClusterNamespaceEntity.<ClusterNamespaceEntity>listAll(Sort.by("name"))
            .stream()
            .map(ClusterInventoryEntityMapper::toDomain)
            .toList();
    }

    @Override
    @Transactional
    public List<ClusterWorkload> findWorkloads(String namespace, WorkloadType workloadType) {
        boolean hasNamespace = namespace != null && !namespace.isBlank();
        Sort sort = Sort.by("namespace").and("kind").and("name");

        List<ClusterWorkloadEntity> rows;
        if (hasNamespace && workloadType != null) {
            rows = ClusterWorkloadEntity.list("namespace = ?1 and kind = ?2", sort, namespace, workloadType);
        } else if (hasNamespace) {
            rows = ClusterWorkloadEntity.list("namespace", sort, namespace);
        } else if (workloadType != null) {
            rows = ClusterWorkloadEntity.list("kind", sort, workloadType);
        } else {
            rows = ClusterWorkloadEntity.listAll(sort);
        }
        return rows.stream().map(ClusterInventoryEntityMapper::toDomain).toList();
    }

    @Override
    @Transactional
    public List<ClusterDatasource> findDatasources() {
        return ClusterDatasourceEntity.<ClusterDatasourceEntity>listAll(Sort.by("namespace").and("type").and("name"))
            .stream()
            .map(ClusterInventoryEntityMapper::toDomain)
            .toList();
    }

    @Override
    @Transactional
    public OffsetDateTime databaseClock() {
        return em.createQuery("select cast(function('clock_timestamp') as OffsetDateTime)", OffsetDateTime.class)
            .getSingleResult();
    }

    @Override
    @Transactional
    public long deleteNamespacesNotSeenSince(OffsetDateTime marker) {
        return ClusterNamespaceEntity.delete("lastSeenAt < ?1", requireMarker(marker));
    }

    @Override
    @Transactional
    public long deleteWorkloadsNotSeenSince(OffsetDateTime marker) {
        return ClusterWorkloadEntity.delete("lastSeenAt < ?1", requireMarker(marker));
    }

    @Override
    @Transactional
    public long deleteDatasourcesNotSeenSince(OffsetDateTime marker) {
        return ClusterDatasourceEntity.delete("lastSeenAt < ?1", requireMarker(marker));
    }

    private static OffsetDateTime requireMarker(OffsetDateTime marker) {
        return Objects.requireNonNull(marker, "marker cannot be null");
    }

    private static String idOrGenerate(String id, String generated) {
        return id != null ? id : generated;
    }
}
