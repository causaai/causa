package com.causa.core.services;

import com.causa.api.dto.response.ClusterInventoryResponseDto;
import com.causa.api.dto.response.ClusterInventoryResponseDto.InventoryCountsDto;
import com.causa.api.dto.response.ClusterMetadataDto;
import com.causa.api.dto.response.DatasourceDto;
import com.causa.api.dto.response.NamespaceDto;
import com.causa.api.dto.response.WorkloadDto;
import com.causa.common.constants.InventoryConstants.Source;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.common.logging.CausaLogger;
import com.causa.common.logging.LogMessages;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.ports.ClusterInventoryRepository;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.openshift.client.OpenShiftClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Cluster Inventory Service
 *
 * <p>Orchestrates the two inventory read paths and owns the shared reconcile step.
 *
 * <ul>
 *   <li><b>Default (cache):</b> reads PostgreSQL only. No Kubernetes call is made.</li>
 *   <li><b>{@code refresh=true} (live):</b> runs namespace, workload and datasource discovery in
 *       parallel, reconciles the database, and returns the live state.</li>
 * </ul>
 *
 * <p><b>Reconcile</b> ({@link #syncAll()}, also used by the watcher for its startup and reconnect
 * re-sync): take a marker from the database clock, discover everything, upsert it, then purge rows
 * not seen since the marker. If any discovery step fails nothing is written and nothing is purged —
 * an outage must never look like an empty cluster. Only one reconcile runs at a time; concurrent
 * callers wait their turn.
 *
 * <p>Reconcile always works on the full, unfiltered cluster, because a purge based on a filtered
 * listing would delete everything outside the filter. The {@code namespace} and {@code workloadType}
 * filters of {@link #getInventory} only narrow the returned workload list; namespace and datasource
 * lists and the per-namespace counts always describe the whole cluster.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class ClusterInventoryService {

    private static final CausaLogger log = CausaLogger.getLogger(ClusterInventoryService.class);

    /** API group served by every OpenShift cluster; it holds the {@code ClusterVersion} resource. */
    private static final String OPENSHIFT_CONFIG_API_GROUP = "config.openshift.io";
    private static final String OPENSHIFT_CLUSTER_VERSION_NAME = "version";

    private final KubernetesClient kubernetesClient;
    private final ClusterInventoryRepository repository;
    private final NamespaceDiscoveryService namespaceService;
    private final WorkloadDiscoveryService workloadService;
    private final DatasourceDiscoveryService datasourceService;

    /** Guarantees one reconcile in flight at a time. */
    private final ReentrantLock reconcileLock = new ReentrantLock();

    @Inject
    public ClusterInventoryService(KubernetesClient kubernetesClient,
                                   ClusterInventoryRepository repository,
                                   NamespaceDiscoveryService namespaceService,
                                   WorkloadDiscoveryService workloadService,
                                   DatasourceDiscoveryService datasourceService) {
        this.kubernetesClient = kubernetesClient;
        this.repository = repository;
        this.namespaceService = namespaceService;
        this.workloadService = workloadService;
        this.datasourceService = datasourceService;
    }

    /** Everything known about the cluster at one point in time. */
    private record Snapshot(List<ClusterNamespace> namespaces,
                            List<ClusterWorkload> workloads,
                            List<ClusterDatasource> datasources) {}

    // ------------------------------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------------------------------

    /**
     * Returns the aggregated inventory.
     *
     * @param namespace    restrict the workload list to one namespace; {@code null} or blank means all
     * @param workloadType restrict the workload list to one kind; {@code null} means all
     * @param refresh      {@code false} reads the database cache only; {@code true} discovers from the
     *                     cluster, reconciles the database and returns the live state
     * @throws ClusterDiscoveryException if {@code refresh} is {@code true} and discovery failed; the
     *                                   database is left untouched in that case
     */
    public ClusterInventoryResponseDto getInventory(String namespace, WorkloadType workloadType, boolean refresh) {
        long startNanos = System.nanoTime();

        if (!refresh) {
            Snapshot cached = readCache();
            log.debug(LogMessages.Inventory.INVENTORY_SERVED_FROM_DB)
                    .field("namespaces", cached.namespaces().size())
                    .field("workloads", cached.workloads().size())
                    .field("datasources", cached.datasources().size())
                    .log();
            return toResponse(cached, namespace, workloadType, Source.CACHE, null, startNanos);
        }

        Snapshot live = reconcile();
        return toResponse(live, namespace, workloadType, Source.LIVE, describeCluster(), startNanos);
    }

    /** @return all cached namespaces with their workload and datasource counts, ordered by name */
    public List<NamespaceDto> listNamespaces() {
        Snapshot cached = readCache();
        return toNamespaceDtos(cached);
    }

    /**
     * @param namespace    {@code null} or blank means all namespaces
     * @param workloadType {@code null} means all kinds
     * @return cached workloads ordered by namespace, kind and name
     */
    public List<WorkloadDto> listWorkloads(String namespace, WorkloadType workloadType) {
        return repository.findWorkloads(namespace, workloadType).stream()
                .map(workloadService::toDto)
                .toList();
    }

    /** @return all cached datasources ordered by namespace, type and name */
    public List<DatasourceDto> listDatasources() {
        return repository.findDatasources().stream()
                .map(datasourceService::toDto)
                .toList();
    }

    private Snapshot readCache() {
        return new Snapshot(
                repository.findNamespaces(),
                repository.findWorkloads(null, null),
                repository.findDatasources());
    }

    // ------------------------------------------------------------------------------------------
    // Reconcile
    // ------------------------------------------------------------------------------------------

    /**
     * Brings the database in line with the cluster: upserts everything discovered and purges rows
     * the cluster no longer has. Used for the watcher's initial sync and for each re-sync after a
     * reconnect.
     *
     * @throws ClusterDiscoveryException if any discovery step failed; nothing was written or purged
     */
    public void syncAll() {
        reconcile();
    }

    private Snapshot reconcile() {
        reconcileLock.lock();
        try {
            log.info(LogMessages.Inventory.INVENTORY_REFRESH_STARTED).log();

            // Taken from the database clock before listing, so every row seen from here on has
            // last_seen_at >= marker and anything older is gone from the cluster.
            OffsetDateTime marker = repository.databaseClock();

            // Throws if any step failed — before anything is written, so no purge can follow.
            Snapshot snapshot = discoverAll();

            repository.upsertNamespaces(snapshot.namespaces());
            repository.upsertWorkloads(snapshot.workloads());
            repository.upsertDatasources(snapshot.datasources());

            long purgedNamespaces = repository.deleteNamespacesNotSeenSince(marker);
            long purgedWorkloads = repository.deleteWorkloadsNotSeenSince(marker);
            long purgedDatasources = repository.deleteDatasourcesNotSeenSince(marker);

            log.info(LogMessages.Inventory.RECONCILE_COMPLETED)
                    .field("namespaces", snapshot.namespaces().size())
                    .field("workloads", snapshot.workloads().size())
                    .field("datasources", snapshot.datasources().size())
                    .field("purgedNamespaces", purgedNamespaces)
                    .field("purgedWorkloads", purgedWorkloads)
                    .field("purgedDatasources", purgedDatasources)
                    .log();
            return snapshot;
        } catch (RuntimeException e) {
            log.error(LogMessages.Inventory.RECONCILE_FAILED)
                    .field("errorType", e.getClass().getSimpleName())
                    .exception(e)
                    .log();
            throw e;
        } finally {
            reconcileLock.unlock();
        }
    }

    /** Runs the three discovery steps in parallel and waits for all of them. */
    private Snapshot discoverAll() {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<List<ClusterNamespace>> namespaces =
                    CompletableFuture.supplyAsync(namespaceService::discoverNamespaces, executor);
            CompletableFuture<List<ClusterWorkload>> workloads =
                    CompletableFuture.supplyAsync(() -> workloadService.discoverWorkloads(null, null), executor);
            CompletableFuture<List<ClusterDatasource>> datasources =
                    CompletableFuture.supplyAsync(datasourceService::discoverDatasources, executor);

            // allOf completes only after every step finished, so no discovery is left running
            // behind a failure.
            CompletableFuture.allOf(namespaces, workloads, datasources).join();
            return new Snapshot(namespaces.join(), workloads.join(), datasources.join());
        } catch (CompletionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof ClusterDiscoveryException discoveryFailure) {
                throw discoveryFailure;
            }
            throw new ClusterDiscoveryException(LogMessages.Inventory.INVENTORY_REFRESH_FAILED, cause);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Response building
    // ------------------------------------------------------------------------------------------

    private ClusterInventoryResponseDto toResponse(Snapshot snapshot, String namespace, WorkloadType workloadType,
                                                   String source, ClusterMetadataDto cluster, long startNanos) {
        List<ClusterWorkload> workloads = snapshot.workloads().stream()
                .filter(w -> matches(w, namespace, workloadType))
                .toList();
        List<NamespaceDto> namespaces = toNamespaceDtos(snapshot);
        List<WorkloadDto> workloadDtos = workloads.stream().map(workloadService::toDto).toList();
        List<DatasourceDto> datasourceDtos = snapshot.datasources().stream().map(datasourceService::toDto).toList();

        InventoryCountsDto counts = new InventoryCountsDto(
                namespaces.size(),
                workloads.size(),
                countBy(workloads, w -> w.kind().name()),
                datasourceDtos.size(),
                countBy(snapshot.datasources(), d -> d.type().name()),
                workloads.stream().mapToInt(w -> w.podNames().size()).sum());

        return new ClusterInventoryResponseDto(
                OffsetDateTime.now(ZoneOffset.UTC),
                (System.nanoTime() - startNanos) / 1_000_000,
                source,
                cluster,
                counts,
                namespaces,
                workloadDtos,
                datasourceDtos);
    }

    /** Namespace DTOs with per-namespace counts taken from the whole cluster, not from a filter. */
    private List<NamespaceDto> toNamespaceDtos(Snapshot snapshot) {
        Map<String, Long> workloadsPerNamespace = snapshot.workloads().stream()
                .collect(Collectors.groupingBy(ClusterWorkload::namespace, Collectors.counting()));
        Map<String, Long> datasourcesPerNamespace = snapshot.datasources().stream()
                .collect(Collectors.groupingBy(ClusterDatasource::namespace, Collectors.counting()));

        return snapshot.namespaces().stream()
                .map(ns -> namespaceService.toDto(
                        ns,
                        workloadsPerNamespace.getOrDefault(ns.name(), 0L).intValue(),
                        datasourcesPerNamespace.getOrDefault(ns.name(), 0L).intValue()))
                .toList();
    }

    private static boolean matches(ClusterWorkload workload, String namespace, WorkloadType workloadType) {
        boolean namespaceMatches = namespace == null || namespace.isBlank() || workload.namespace().equals(namespace);
        return namespaceMatches && (workloadType == null || workload.kind() == workloadType);
    }

    private static <T> Map<String, Integer> countBy(List<T> items, Function<T, String> key) {
        return items.stream().collect(Collectors.toMap(key, i -> 1, Integer::sum, TreeMap::new));
    }

    // ------------------------------------------------------------------------------------------
    // Cluster metadata
    // ------------------------------------------------------------------------------------------

    /**
     * Describes the cluster: API server URL, Kubernetes version, and the OpenShift flag and version.
     *
     * <p>Metadata is informational, so a failed lookup is logged and the field left out rather than
     * failing the inventory request.
     */
    ClusterMetadataDto describeCluster() {
        String apiServerUrl = kubernetesClient.getMasterUrl() == null ? null : kubernetesClient.getMasterUrl().toString();
        String kubernetesVersion = null;
        boolean openshift = false;
        String openshiftVersion = null;

        try {
            var versionInfo = kubernetesClient.getKubernetesVersion();
            kubernetesVersion = versionInfo == null ? null : versionInfo.getGitVersion();
        } catch (RuntimeException e) {
            logMetadataFailure(e);
        }

        try {
            openshift = kubernetesClient.hasApiGroup(OPENSHIFT_CONFIG_API_GROUP, false);
            if (openshift) {
                openshiftVersion = openShiftVersion();
            }
        } catch (RuntimeException e) {
            logMetadataFailure(e);
        }

        return new ClusterMetadataDto(apiServerUrl, kubernetesVersion, openshift, openshiftVersion);
    }

    private String openShiftVersion() {
        var clusterVersion = kubernetesClient.adapt(OpenShiftClient.class)
                .config().clusterVersions().withName(OPENSHIFT_CLUSTER_VERSION_NAME).get();
        if (clusterVersion == null || clusterVersion.getStatus() == null || clusterVersion.getStatus().getDesired() == null) {
            return null;
        }
        return clusterVersion.getStatus().getDesired().getVersion();
    }

    private static void logMetadataFailure(RuntimeException e) {
        log.warn(LogMessages.Inventory.CLUSTER_METADATA_UNAVAILABLE)
                .field("errorType", e.getClass().getSimpleName())
                .field("message", e.getMessage())
                .log();
    }
}
