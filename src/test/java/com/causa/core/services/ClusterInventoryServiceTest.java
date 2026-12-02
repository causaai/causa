package com.causa.core.services;

import com.causa.api.dto.response.ClusterInventoryResponseDto;
import com.causa.api.dto.response.DatasourceDto;
import com.causa.api.dto.response.NamespaceDto;
import com.causa.api.dto.response.WorkloadDto;
import com.causa.common.constants.InventoryConstants.Source;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.ports.ClusterInventoryRepository;
import io.fabric8.kubernetes.client.KubernetesClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ClusterInventoryService}. The Kubernetes client, the repository and the
 * discovery services are mocked.
 *
 * @since 0.0.8
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ClusterInventoryService Tests")
class ClusterInventoryServiceTest {

    private static final OffsetDateTime MARKER = OffsetDateTime.parse("2026-01-10T12:00:00Z");
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2026-01-07T07:30:00Z");

    @Mock private KubernetesClient kubernetesClient;
    @Mock private ClusterInventoryRepository repository;
    @Mock private NamespaceDiscoveryService namespaceService;
    @Mock private WorkloadDiscoveryService workloadService;
    @Mock private DatasourceDiscoveryService datasourceService;

    private ClusterInventoryService service;

    @BeforeEach
    void setUp() {
        service = new ClusterInventoryService(kubernetesClient, repository, namespaceService, workloadService, datasourceService);
        // The DTO mappers are covered by their own tests; here they only need to be distinguishable.
        lenient().when(namespaceService.toDto(any(), anyInt(), anyInt()))
                .thenAnswer(i -> new NamespaceDto(
                        ((ClusterNamespace) i.getArgument(0)).name(), "Active", "Application", CREATED, "3d4h",
                        Map.of(), i.getArgument(1), i.getArgument(2)));
        lenient().when(workloadService.toDto(any())).thenAnswer(i -> {
            ClusterWorkload w = i.getArgument(0);
            return new WorkloadDto(w.name(), w.namespace(), w.kind(), w.apiGroup(), w.status(),
                    w.desiredReplicas(), w.readyReplicas(), w.availableReplicas(), CREATED, "3d4h", Map.of(), List.of(), w.podNames());
        });
        lenient().when(datasourceService.toDto(any())).thenAnswer(i -> {
            ClusterDatasource d = i.getArgument(0);
            return new DatasourceDto(d.name(), d.namespace(), d.type(), d.status(),
                    d.provider(), null, Map.of(), CREATED, "3d4h");
        });
    }

    private static ClusterNamespace namespace(String name) {
        return new ClusterNamespace(null, name, "Active", "Application", CREATED, Map.of(), null, null, null);
    }

    private static ClusterWorkload workload(String ns, WorkloadType kind, String name, String... pods) {
        return new ClusterWorkload(null, ns, name, kind, null, "Healthy", 1, 1, 1, CREATED,
                Map.of(), List.of(), List.of(pods), null, null, null);
    }

    private static ClusterDatasource datasource(String ns, DatasourceType type, String name) {
        return new ClusterDatasource(null, ns, name, type, "Active", "provider", null, Map.of(), CREATED, null, null, null);
    }

    private void givenCluster(List<ClusterNamespace> namespaces, List<ClusterWorkload> workloads, List<ClusterDatasource> datasources) {
        when(repository.databaseClock()).thenReturn(MARKER);
        when(namespaceService.discoverNamespaces()).thenReturn(namespaces);
        when(workloadService.discoverWorkloads(null, null)).thenReturn(workloads);
        when(datasourceService.discoverDatasources()).thenReturn(datasources);
    }

    // ---------------------------------------------------------------------------------------
    // Default path — database only
    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("default path (refresh=false)")
    class CachePath {

        @BeforeEach
        void cached() {
            when(repository.findNamespaces()).thenReturn(List.of(namespace("shop"), namespace("monitoring")));
            when(repository.findWorkloads(null, null)).thenReturn(List.of(
                    workload("shop", WorkloadType.DEPLOYMENT, "web", "web-1", "web-2"),
                    workload("shop", WorkloadType.STATEFULSET, "db", "db-0")));
            when(repository.findDatasources()).thenReturn(List.of(datasource("monitoring", DatasourceType.PROMETHEUS, "prom")));
        }

        @Test
        @DisplayName("makes zero Kubernetes client calls and never touches discovery or the database write path")
        void makesNoKubernetesCalls() {
            ClusterInventoryResponseDto response = service.getInventory(null, null, false);

            assertThat(response.source()).isEqualTo(Source.CACHE);
            verifyNoInteractions(kubernetesClient);
            verify(namespaceService, never()).discoverNamespaces();
            verify(workloadService, never()).discoverWorkloads(any(), any());
            verify(datasourceService, never()).discoverDatasources();
            verify(repository, never()).upsertNamespaces(any());
            verify(repository, never()).deleteNamespacesNotSeenSince(any());
        }

        @Test
        @DisplayName("assembles counts and per-namespace totals from the cache; cluster metadata is omitted")
        void assemblesCounts() {
            ClusterInventoryResponseDto response = service.getInventory(null, null, false);

            assertThat(response.cluster()).isNull();
            assertThat(response.counts().totalNamespaces()).isEqualTo(2);
            assertThat(response.counts().totalWorkloads()).isEqualTo(2);
            assertThat(response.counts().workloadsByType()).containsEntry("DEPLOYMENT", 1).containsEntry("STATEFULSET", 1);
            assertThat(response.counts().totalDatasources()).isEqualTo(1);
            assertThat(response.counts().datasourcesByType()).containsEntry("PROMETHEUS", 1);
            assertThat(response.counts().totalPods()).isEqualTo(3);
            assertThat(response.namespaces()).extracting("name", "workloadCount", "datasourceCount")
                    .containsExactly(
                            tuple("shop", 2, 0),
                            tuple("monitoring", 0, 1));
        }

        @Test
        @DisplayName("filters narrow only the workload list; namespace counts still describe the whole cluster")
        void filtersNarrowWorkloadsOnly() {
            ClusterInventoryResponseDto response = service.getInventory("shop", WorkloadType.STATEFULSET, false);

            assertThat(response.workloads()).extracting("name").containsExactly("db");
            assertThat(response.counts().totalWorkloads()).isEqualTo(1);
            assertThat(response.namespaces()).hasSize(2);
            assertThat(response.namespaces().get(0).workloadCount()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("listing endpoints read the repository with their filters")
    void listingReadsRepository() {
        when(repository.findWorkloads("shop", WorkloadType.JOB)).thenReturn(List.of(workload("shop", WorkloadType.JOB, "migrate")));

        assertThat(service.listWorkloads("shop", WorkloadType.JOB)).extracting("name").containsExactly("migrate");
        verifyNoInteractions(kubernetesClient);
    }

    // ---------------------------------------------------------------------------------------
    // refresh=true — discover, reconcile, return live state
    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("refresh=true")
    class Refresh {

        @Test
        @DisplayName("takes the marker first, upserts everything, then purges with that marker")
        void marksUpsertsThenPurges() {
            givenCluster(List.of(namespace("shop")),
                    List.of(workload("shop", WorkloadType.DEPLOYMENT, "web")),
                    List.of(datasource("shop", DatasourceType.GRAFANA, "grafana")));

            service.getInventory(null, null, true);

            InOrder order = inOrder(repository);
            order.verify(repository).databaseClock();
            order.verify(repository).upsertNamespaces(List.of(namespace("shop")));
            order.verify(repository).upsertWorkloads(any());
            order.verify(repository).upsertDatasources(any());
            order.verify(repository).deleteNamespacesNotSeenSince(MARKER);
            order.verify(repository).deleteWorkloadsNotSeenSince(MARKER);
            order.verify(repository).deleteDatasourcesNotSeenSince(MARKER);
        }

        @Test
        @DisplayName("returns the live state, not a database re-read")
        void returnsLiveState() throws Exception {
            givenCluster(List.of(namespace("shop")),
                    List.of(workload("shop", WorkloadType.DEPLOYMENT, "web", "web-1")), List.of());
            when(kubernetesClient.getMasterUrl()).thenReturn(URI.create("https://api.example:6443").toURL());

            ClusterInventoryResponseDto response = service.getInventory(null, null, true);

            assertThat(response.source()).isEqualTo(Source.LIVE);
            assertThat(response.cluster().apiServerUrl()).isEqualTo("https://api.example:6443");
            assertThat(response.counts().totalPods()).isEqualTo(1);
            verify(repository, never()).findNamespaces();
            verify(repository, never()).findWorkloads(any(), any());
        }

        @Test
        @DisplayName("reconciles drift: new and changed resources are upserted, deleted ones are purged by the marker")
        void reconcilesDrift() {
            // First pass sees web and old; second pass sees a changed web and a new api, and no old.
            when(repository.databaseClock()).thenReturn(MARKER);
            when(namespaceService.discoverNamespaces()).thenReturn(List.of(namespace("shop")));
            when(datasourceService.discoverDatasources()).thenReturn(List.of());
            ClusterWorkload web = workload("shop", WorkloadType.DEPLOYMENT, "web");
            ClusterWorkload old = workload("shop", WorkloadType.DEPLOYMENT, "old");
            ClusterWorkload webChanged = new ClusterWorkload(null, "shop", "web", WorkloadType.DEPLOYMENT, null, "Degraded",
                    3, 0, 0, CREATED, Map.of(), List.of(), List.of(), null, null, null);
            ClusterWorkload api = workload("shop", WorkloadType.DEPLOYMENT, "api");
            when(workloadService.discoverWorkloads(null, null))
                    .thenReturn(List.of(web, old))
                    .thenReturn(List.of(webChanged, api));

            service.syncAll();
            service.syncAll();

            verify(repository).upsertWorkloads(List.of(web, old));
            verify(repository).upsertWorkloads(List.of(webChanged, api));
            // Rows absent from the second pass keep their old last_seen_at and fall below the marker.
            verify(repository, times(2)).deleteWorkloadsNotSeenSince(MARKER);
        }

        @Test
        @DisplayName("a failed discovery step writes nothing and purges nothing")
        void failedStepLeavesDatabaseUntouched() {
            when(repository.databaseClock()).thenReturn(MARKER);
            when(namespaceService.discoverNamespaces()).thenReturn(List.of(namespace("shop")));
            when(workloadService.discoverWorkloads(null, null)).thenThrow(new ClusterDiscoveryException("workloads failed", "ApiError"));
            when(datasourceService.discoverDatasources()).thenReturn(List.of());

            assertThatThrownBy(() -> service.getInventory(null, null, true))
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasMessage("workloads failed");

            verify(repository).databaseClock();
            verifyNoMoreInteractions(repository);
        }

        @Test
        @DisplayName("each failing step blocks the purge")
        void anyFailingStepBlocksPurge() {
            when(repository.databaseClock()).thenReturn(MARKER);
            when(namespaceService.discoverNamespaces()).thenThrow(new ClusterDiscoveryException("ns failed", "ApiError"));
            when(workloadService.discoverWorkloads(null, null)).thenReturn(List.of());
            when(datasourceService.discoverDatasources()).thenReturn(List.of());

            assertThatThrownBy(service::syncAll).isInstanceOf(ClusterDiscoveryException.class);

            verify(repository, never()).deleteNamespacesNotSeenSince(any());
            verify(repository, never()).deleteWorkloadsNotSeenSince(any());
            verify(repository, never()).deleteDatasourcesNotSeenSince(any());
        }

        @Test
        @DisplayName("an unexpected failure is wrapped as a discovery failure, still without a purge")
        void unexpectedFailureIsWrapped() {
            when(repository.databaseClock()).thenReturn(MARKER);
            when(namespaceService.discoverNamespaces()).thenThrow(new IllegalStateException("boom"));
            when(workloadService.discoverWorkloads(null, null)).thenReturn(List.of());
            when(datasourceService.discoverDatasources()).thenReturn(List.of());

            assertThatThrownBy(service::syncAll)
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCauseInstanceOf(IllegalStateException.class);

            verify(repository, never()).deleteNamespacesNotSeenSince(any());
        }

        @Test
        @DisplayName("a database failure during upsert propagates and blocks the purge")
        void upsertFailureBlocksPurge() {
            givenCluster(List.of(namespace("shop")), List.of(), List.of());
            doThrow(new IllegalStateException("db down")).when(repository).upsertNamespaces(any());

            assertThatThrownBy(service::syncAll).isInstanceOf(IllegalStateException.class);

            verify(repository, never()).deleteNamespacesNotSeenSince(any());
        }

        @Test
        @DisplayName("metadata lookups that fail are left out instead of failing the refresh")
        void metadataFailureDoesNotFailRefresh() {
            givenCluster(List.of(), List.of(), List.of());
            when(kubernetesClient.getKubernetesVersion()).thenThrow(new IllegalStateException("no version"));
            when(kubernetesClient.hasApiGroup("config.openshift.io", false)).thenThrow(new IllegalStateException("no discovery"));

            ClusterInventoryResponseDto response = service.getInventory(null, null, true);

            assertThat(response.cluster().kubernetesVersion()).isNull();
            assertThat(response.cluster().openshift()).isFalse();
        }

        @Test
        @DisplayName("concurrent refreshes run one at a time and leave consistent calls")
        void concurrentRefreshesAreSerialised() throws Exception {
            AtomicInteger running = new AtomicInteger();
            AtomicInteger maxRunning = new AtomicInteger();
            when(repository.databaseClock()).thenAnswer(i -> {
                maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
                Thread.sleep(30);
                return MARKER;
            });
            when(namespaceService.discoverNamespaces()).thenReturn(List.of(namespace("shop")));
            when(workloadService.discoverWorkloads(null, null)).thenReturn(List.of());
            when(datasourceService.discoverDatasources()).thenReturn(List.of());
            doAnswer(i -> {
                running.decrementAndGet();
                return 0L;
            }).when(repository).deleteDatasourcesNotSeenSince(any());

            int callers = 6;
            ExecutorService pool = Executors.newFixedThreadPool(callers);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    service.syncAll();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(10, TimeUnit.SECONDS);
            }
            pool.shutdownNow();

            // running goes up at the start of a reconcile and down at its end: it never exceeded one.
            assertThat(maxRunning.get()).isEqualTo(1);
            verify(repository, times(callers)).deleteNamespacesNotSeenSince(MARKER);
        }
    }
}
