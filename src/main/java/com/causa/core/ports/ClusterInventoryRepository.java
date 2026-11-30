package com.causa.core.ports;

import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/**
 * Outbound port for the cluster inventory cache.
 *
 * <p>Upserts are atomic and keyed on each table's natural key. An existing row keeps its {@code id},
 * and {@code last_seen_at} is always set by the database. Purge markers must come from
 * {@link #databaseClock()} and be taken before the cluster is listed.
 *
 * @since 0.0.8
 */
public interface ClusterInventoryRepository {

    void upsertNamespace(ClusterNamespace namespace);

    /** Later duplicates of a key win. */
    void upsertNamespaces(Collection<ClusterNamespace> namespaces);

    void upsertWorkload(ClusterWorkload workload);

    /** Later duplicates of a key win. */
    void upsertWorkloads(Collection<ClusterWorkload> workloads);

    void upsertDatasource(ClusterDatasource datasource);

    /** Later duplicates of a key win. */
    void upsertDatasources(Collection<ClusterDatasource> datasources);

    /** @return {@code true} if a row was deleted */
    boolean deleteNamespace(String name);

    /** @return {@code true} if a row was deleted; the API group is implied by {@code kind} */
    boolean deleteWorkload(String namespace, WorkloadType kind, String name);

    /** @return {@code true} if a row was deleted */
    boolean deleteDatasource(String namespace, DatasourceType type, String name);

    /** @return all namespaces ordered by name */
    List<ClusterNamespace> findNamespaces();

    /**
     * @param namespace    {@code null} or blank means all namespaces
     * @param workloadType {@code null} means all kinds
     * @return workloads ordered by namespace, kind (enum name) and name
     */
    List<ClusterWorkload> findWorkloads(String namespace, WorkloadType workloadType);

    /** @return all datasources ordered by namespace, type and name */
    List<ClusterDatasource> findDatasources();

    /** Database wall-clock time ({@code clock_timestamp()}), for use as a purge marker. */
    OffsetDateTime databaseClock();

    /** @return the number of rows deleted */
    long deleteNamespacesNotSeenSince(OffsetDateTime marker);

    /** @return the number of rows deleted */
    long deleteWorkloadsNotSeenSince(OffsetDateTime marker);

    /** @return the number of rows deleted */
    long deleteDatasourcesNotSeenSince(OffsetDateTime marker);
}
