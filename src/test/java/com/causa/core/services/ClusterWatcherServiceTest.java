package com.causa.core.services;

import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.ports.ClusterInventoryRepository;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.GenericKubernetesResourceBuilder;
import io.fabric8.kubernetes.api.model.Namespace;
import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodBuilder;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.api.model.apps.DeploymentListBuilder;
import io.fabric8.kubernetes.api.model.apps.StatefulSetListBuilder;
import io.fabric8.kubernetes.api.model.apps.StatefulSetBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.Watch;
import io.fabric8.kubernetes.client.Watcher;
import io.fabric8.kubernetes.client.WatcherException;
import io.fabric8.kubernetes.client.dsl.AnyNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.AppsAPIGroupDSL;
import io.fabric8.kubernetes.client.dsl.FilterWatchListDeletable;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.Watchable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ClusterWatcherService}.
 *
 * <p>The Kubernetes client and the repository are mocked. Every {@code watch(...)} call is
 * intercepted, so a test can deliver events and close watches by hand.
 *
 * @since 0.0.8
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ClusterWatcherService Tests")
class ClusterWatcherServiceTest {

    private static final long WAIT_MS = 5_000;

    @Mock private KubernetesClient kubernetesClient;
    @Mock private ClusterInventoryRepository repository;
    @Mock private ClusterInventoryService inventoryService;
    @Mock private NamespaceDiscoveryService namespaceService;
    @Mock private WorkloadDiscoveryService workloadService;
    @Mock private DatasourceDiscoveryService datasourceService;

    /** Every watch opened, in order, with the watcher registered for it. */
    private final List<OpenedWatch> opened = new CopyOnWriteArrayList<>();

    private final MixedOperation deployments = mock(MixedOperation.class);
    private final MixedOperation statefulSetOps = mock(MixedOperation.class);

    private ClusterWatcherService watcher;

    private record OpenedWatch(Watcher<?> watcher, Watch watch) {}

    @BeforeEach
    void setUp() {
        watcher = newWatcher(true);
    }

    @AfterEach
    void tearDown() {
        watcher.stop();
    }

    private ClusterWatcherService newWatcher(boolean enabled) {
        ClusterWatcherService service = new ClusterWatcherService(
                kubernetesClient, repository, inventoryService, namespaceService, workloadService, datasourceService, enabled);
        service.initialBackoff = Duration.ofMillis(20);
        service.maxBackoff = Duration.ofMillis(100);
        service.podRefreshDebounce = Duration.ofMillis(50);
        return service;
    }

    /**
     * Mockito's deep stubs cannot resolve the generic return types of the Fabric8 DSL, so every
     * operation the watcher touches is mocked explicitly.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Watchable interceptedWatchable(Class<? extends Watchable> type) {
        Watchable source = mock(type);
        lenient().when(source.watch(any(Watcher.class))).thenAnswer(i -> {
            Watch watch = mock(Watch.class);
            opened.add(new OpenedWatch(i.getArgument(0), watch));
            return watch;
        });
        return source;
    }

    /** An {@code operation.inAnyNamespace()} whose {@code watch(...)} is intercepted. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private AnyNamespaceOperation anyNamespace(MixedOperation operation) {
        AnyNamespaceOperation any = (AnyNamespaceOperation) interceptedWatchable(AnyNamespaceOperation.class);
        lenient().when(operation.inAnyNamespace()).thenReturn(any);
        return any;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void interceptAllWatches() {
        NonNamespaceOperation namespaces = (NonNamespaceOperation) interceptedWatchable(NonNamespaceOperation.class);
        lenient().when(kubernetesClient.namespaces()).thenReturn(namespaces);

        AppsAPIGroupDSL apps = mock(AppsAPIGroupDSL.class);
        lenient().when(kubernetesClient.apps()).thenReturn(apps);
        anyNamespace(deployments);
        lenient().when(apps.deployments()).thenReturn(deployments);
        anyNamespace(statefulSetOps);
        lenient().when(apps.statefulSets()).thenReturn(statefulSetOps);

        MixedOperation pods = mock(MixedOperation.class);
        anyNamespace(pods);
        lenient().when(kubernetesClient.pods()).thenReturn(pods);

        MixedOperation services = mock(MixedOperation.class);
        anyNamespace(services);
        lenient().when(kubernetesClient.services()).thenReturn(services);

        // ConfigMaps are watched with a server-side label filter: inAnyNamespace().withLabel(k, v).
        MixedOperation configMaps = mock(MixedOperation.class);
        AnyNamespaceOperation configMapsAny = mock(AnyNamespaceOperation.class);
        FilterWatchListDeletable labelled = (FilterWatchListDeletable) interceptedWatchable(FilterWatchListDeletable.class);
        lenient().when(configMapsAny.withLabel("causa.io/datasource", "true")).thenReturn(labelled);
        lenient().when(configMaps.inAnyNamespace()).thenReturn(configMapsAny);
        lenient().when(kubernetesClient.configMaps()).thenReturn(configMaps);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void listInNamespace(MixedOperation operation, String namespace, KubernetesResourceList list) {
        NonNamespaceOperation inNamespace = mock(NonNamespaceOperation.class);
        lenient().when(inNamespace.list()).thenReturn(list);
        lenient().when(operation.inNamespace(namespace)).thenReturn(inNamespace);
    }

    /** Starts the watcher and waits until the initial sync has run and the six core watches are open. */
    private void startAndAwaitSync() {
        interceptAllWatches();
        watcher.start();
        verify(inventoryService, timeout(WAIT_MS)).syncAll();
        assertThat(opened).hasSize(6);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void deliver(OpenedWatch w, Watcher.Action action, Object resource) {
        ((Watcher) w.watcher()).eventReceived(action, resource);
    }

    /** The watchers registered in the order {@link ClusterWatcherService} opens them. */
    private OpenedWatch namespaces()   { return opened.get(0); }
    private OpenedWatch deployments()  { return opened.get(1); }
    private OpenedWatch statefulSets() { return opened.get(2); }
    private OpenedWatch pods()         { return opened.get(3); }
    private OpenedWatch services()     { return opened.get(4); }
    private OpenedWatch configMaps()   { return opened.get(5); }

    private static Namespace namespace(String name) {
        return new NamespaceBuilder().withNewMetadata().withName(name).endMetadata().build();
    }

    private static Deployment deployment(String ns, String name) {
        return new DeploymentBuilder().withNewMetadata().withNamespace(ns).withName(name).endMetadata().build();
    }

    private static Pod pod(String ns, String name, boolean owned) {
        PodBuilder builder = new PodBuilder().withNewMetadata().withNamespace(ns).withName(name).endMetadata();
        if (owned) {
            builder.editMetadata().addNewOwnerReference().withKind("ReplicaSet").withName("rs").withApiVersion("apps/v1")
                    .withUid("u").endOwnerReference().endMetadata();
        }
        return builder.build();
    }

    // ---------------------------------------------------------------------------------------
    // Startup
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("disabled: nothing starts, no initial sync, no watch, no Kubernetes call")
    void disabledDoesNothing() throws Exception {
        ClusterWatcherService disabled = newWatcher(false);

        disabled.start();
        Thread.sleep(100);
        disabled.stop();

        verifyNoInteractions(inventoryService, repository, kubernetesClient);
    }

    @Test
    @DisplayName("enabled: watches are opened first, then the initial sync runs")
    void opensWatchesThenSyncs() {
        startAndAwaitSync();

        // Watches exist before syncAll() returns, so a change made while listing is not lost.
        verify(inventoryService, times(1)).syncAll();
        verify(repository, never()).deleteNamespacesNotSeenSince(any());
    }

    // ---------------------------------------------------------------------------------------
    // Events — one repository call per event type and resource
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("namespace ADDED and MODIFIED upsert, DELETED deletes by name")
    void namespaceEvents() {
        startAndAwaitSync();
        ClusterNamespace mapped = new ClusterNamespace(null, "shop", "Active", "Application", null, Map.of(), null, null, null);
        when(namespaceService.toClusterNamespace(any(Namespace.class))).thenReturn(mapped);

        deliver(namespaces(), Watcher.Action.ADDED, namespace("shop"));
        deliver(namespaces(), Watcher.Action.MODIFIED, namespace("shop"));
        deliver(namespaces(), Watcher.Action.DELETED, namespace("shop"));

        verify(repository, times(2)).upsertNamespace(mapped);
        verify(repository).deleteNamespace("shop");
    }

    @Test
    @DisplayName("deployment events upsert the mapped workload with its namespace's pods, or delete by natural key")
    void deploymentEvents() {
        startAndAwaitSync();
        List<Pod> pods = List.of(pod("shop", "web-1", true));
        when(workloadService.listPods("shop")).thenReturn(pods);
        ClusterWorkload mapped = new ClusterWorkload(null, "shop", "web", WorkloadType.DEPLOYMENT, null, "Healthy",
                1, 1, 1, null, Map.of(), List.of(), List.of(), null, null, null);
        Deployment d = deployment("shop", "web");
        when(workloadService.toClusterWorkload(d, pods)).thenReturn(mapped);

        deliver(deployments(), Watcher.Action.ADDED, d);
        deliver(deployments(), Watcher.Action.DELETED, d);

        verify(repository).upsertWorkload(mapped);
        verify(repository).deleteWorkload("shop", WorkloadType.DEPLOYMENT, "web");
    }

    @Test
    @DisplayName("statefulset DELETED deletes by natural key")
    void statefulSetDelete() {
        startAndAwaitSync();
        var sts = new StatefulSetBuilder()
                .withNewMetadata().withNamespace("shop").withName("db").endMetadata().build();

        deliver(statefulSets(), Watcher.Action.DELETED, sts);

        verify(repository).deleteWorkload("shop", WorkloadType.STATEFULSET, "db");
    }

    @Test
    @DisplayName("service events upsert a recognised datasource, delete it, and ignore unrelated services")
    void serviceEvents() {
        startAndAwaitSync();
        Service prom = new ServiceBuilder().withNewMetadata().withNamespace("mon").withName("prometheus-k8s").endMetadata().build();
        Service other = new ServiceBuilder().withNewMetadata().withNamespace("shop").withName("web").endMetadata().build();
        ClusterDatasource ds = new ClusterDatasource(null, "mon", "prometheus-k8s", DatasourceType.PROMETHEUS, "Active",
                "p", null, Map.of(), null, null, null, null);
        when(datasourceService.toClusterDatasource(prom)).thenReturn(Optional.of(ds));
        when(datasourceService.toClusterDatasource(other)).thenReturn(Optional.empty());

        deliver(services(), Watcher.Action.ADDED, prom);
        deliver(services(), Watcher.Action.DELETED, prom);
        deliver(services(), Watcher.Action.ADDED, other);

        verify(repository).upsertDatasource(ds);
        verify(repository).deleteDatasource("mon", DatasourceType.PROMETHEUS, "prometheus-k8s");
        verify(repository, times(1)).upsertDatasource(any());
    }

    @Test
    @DisplayName("a labeled ConfigMap is upserted, and deleted by key even once the label is gone")
    void configMapEvents() {
        startAndAwaitSync();
        ConfigMap cm = new ConfigMapBuilder().withNewMetadata().withNamespace("shop").withName("ds").endMetadata().build();
        ClusterDatasource ds = new ClusterDatasource(null, "shop", "ds", DatasourceType.CONFIGMAP_DATASOURCE, "Active",
                "c", null, Map.of(), null, null, null, null);
        when(datasourceService.toClusterDatasource(cm)).thenReturn(Optional.of(ds));

        deliver(configMaps(), Watcher.Action.MODIFIED, cm);
        deliver(configMaps(), Watcher.Action.DELETED, cm);

        verify(repository).upsertDatasource(ds);
        verify(repository).deleteDatasource("shop", DatasourceType.CONFIGMAP_DATASOURCE, "ds");
    }

    @Test
    @DisplayName("BOOKMARK and ERROR events persist nothing")
    void bookmarkAndErrorAreIgnored() {
        startAndAwaitSync();

        deliver(namespaces(), Watcher.Action.BOOKMARK, namespace("shop"));
        deliver(namespaces(), Watcher.Action.ERROR, namespace("shop"));

        verifyNoInteractions(namespaceService);
        verify(repository, never()).upsertNamespace(any());
        verify(repository, never()).deleteNamespace(anyString());
    }

    @Test
    @DisplayName("a repository failure on one event is contained and later events still persist")
    void eventFailureIsContained() {
        startAndAwaitSync();
        when(namespaceService.toClusterNamespace(any(Namespace.class)))
                .thenReturn(new ClusterNamespace(null, "a", "Active", "Application", null, Map.of(), null, null, null));
        doThrow(new IllegalStateException("db down")).doNothing().when(repository).upsertNamespace(any());

        deliver(namespaces(), Watcher.Action.ADDED, namespace("a"));
        deliver(namespaces(), Watcher.Action.ADDED, namespace("b"));

        verify(repository, times(2)).upsertNamespace(any());
        verify(repository, never()).deleteNamespacesNotSeenSince(any());
    }

    // ---------------------------------------------------------------------------------------
    // Pods
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("a standalone pod is persisted as a workload of its own and deleted by key")
    void standalonePodEvents() {
        startAndAwaitSync();
        Pod standalone = pod("shop", "debug", false);
        ClusterWorkload mapped = new ClusterWorkload(null, "shop", "debug", WorkloadType.POD, null, "Running",
                1, 1, 1, null, Map.of(), List.of(), List.of("debug"), null, null, null);
        when(workloadService.toClusterWorkload(standalone)).thenReturn(mapped);

        deliver(pods(), Watcher.Action.ADDED, standalone);
        deliver(pods(), Watcher.Action.DELETED, standalone);

        verify(repository).upsertWorkload(mapped);
        verify(repository).deleteWorkload("shop", WorkloadType.POD, "debug");
    }

    @Test
    @DisplayName("a burst of events for controller-owned pods triggers one debounced refresh of the namespace")
    void ownedPodBurstRefreshesOnce() {
        startAndAwaitSync();
        List<Pod> pods = List.of(pod("shop", "web-1", true));
        Deployment d = deployment("shop", "web");
        when(workloadService.listPods("shop")).thenReturn(pods);
        listInNamespace(deployments, "shop", new DeploymentListBuilder().withItems(d).build());
        listInNamespace(statefulSetOps, "shop", new StatefulSetListBuilder().build());
        ClusterWorkload mapped = new ClusterWorkload(null, "shop", "web", WorkloadType.DEPLOYMENT, null, "Healthy",
                1, 1, 1, null, Map.of(), List.of(), List.of("web-1"), null, null, null);
        when(workloadService.toClusterWorkload(d, pods)).thenReturn(mapped);

        for (int i = 0; i < 20; i++) {
            deliver(pods(), Watcher.Action.MODIFIED, pod("shop", "web-" + i, true));
        }

        verify(repository, timeout(WAIT_MS).times(1)).upsertWorkload(mapped);
        verify(repository, never()).deleteWorkload(anyString(), any(), anyString());
    }

    // ---------------------------------------------------------------------------------------
    // Reconnect, retry and the no-purge guarantee
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("a watch that closes with an error closes all watches, then reconnects and re-syncs")
    void reconnectsAfterErrorClose() {
        startAndAwaitSync();
        OpenedWatch first = namespaces();

        ((Watcher<?>) first.watcher()).onClose(new WatcherException("connection reset"));

        verify(inventoryService, timeout(WAIT_MS).times(2)).syncAll();
        // The first cycle's watches were all closed, and a fresh set was opened.
        opened.subList(0, 6).forEach(w -> verify(w.watch()).close());
        assertThat(opened.size()).isGreaterThanOrEqualTo(12);
    }

    @Test
    @DisplayName("a watch that closes cleanly also reconnects and re-syncs")
    void reconnectsAfterCleanClose() {
        startAndAwaitSync();

        deployments().watcher().onClose();

        verify(inventoryService, timeout(WAIT_MS).times(2)).syncAll();
    }

    @Test
    @DisplayName("a failed initial sync is retried with backoff, and a failure never purges")
    void failedSyncIsRetriedWithoutPurging() {
        interceptAllWatches();
        AtomicInteger calls = new AtomicInteger();
        doAnswer(i -> {
            if (calls.incrementAndGet() < 3) {
                throw new ClusterDiscoveryException("api down", "ApiError");
            }
            return null;
        }).when(inventoryService).syncAll();

        watcher.start();

        verify(inventoryService, timeout(WAIT_MS).times(3)).syncAll();
        // The watcher only ever delegates the purge to syncAll(); it never purges itself.
        verify(repository, never()).deleteNamespacesNotSeenSince(any());
        verify(repository, never()).deleteWorkloadsNotSeenSince(any());
        verify(repository, never()).deleteDatasourcesNotSeenSince(any());
    }

    @Test
    @DisplayName("a failure while opening watches is retried, and the half-opened watches are closed")
    void failureOpeningWatchesIsRetried() {
        AtomicInteger attempts = new AtomicInteger();
        interceptAllWatches();
        AnyNamespaceOperation failing = mock(AnyNamespaceOperation.class);
        when(failing.watch(any(Watcher.class))).thenAnswer(i -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("forbidden");
            }
            Watch watch = mock(Watch.class);
            opened.add(new OpenedWatch(i.getArgument(0), watch));
            return watch;
        });
        when(deployments.inAnyNamespace()).thenReturn(failing);

        watcher.start();

        verify(inventoryService, timeout(WAIT_MS).times(1)).syncAll();
        // The namespace watch from the failed attempt was closed.
        verify(opened.get(0).watch()).close();
    }

    @Test
    @DisplayName("a missing Prometheus Operator API is skipped without failing the other watches")
    void missingCrdsAreSkipped() {
        startAndAwaitSync();

        verify(kubernetesClient, never()).genericKubernetesResources(anyString(), anyString());
    }

    @Test
    @DisplayName("Prometheus CRD watches fail soft")
    void crdWatchFailureFailsSoft() {
        when(kubernetesClient.hasApiGroup("monitoring.coreos.com", false)).thenReturn(true);
        when(kubernetesClient.genericKubernetesResources(anyString(), anyString()))
                .thenThrow(new IllegalStateException("crd gone"));
        interceptAllWatches();

        watcher.start();

        verify(inventoryService, timeout(WAIT_MS).times(1)).syncAll();
        assertThat(opened).hasSize(6);
    }

    @Test
    @DisplayName("Prometheus CRD events upsert and delete datasources")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void crdEvents() {
        when(kubernetesClient.hasApiGroup("monitoring.coreos.com", false)).thenReturn(true);
        interceptAllWatches();
        MixedOperation operation = mock(MixedOperation.class);
        anyNamespace(operation);
        when(kubernetesClient.genericKubernetesResources(anyString(), anyString())).thenReturn(operation);
        watcher.start();
        verify(inventoryService, timeout(WAIT_MS)).syncAll();
        assertThat(opened).hasSize(8);
        GenericKubernetesResource prometheus = new GenericKubernetesResourceBuilder()
                .withNewMetadata().withNamespace("mon").withName("k8s").endMetadata().build();
        ClusterDatasource ds = new ClusterDatasource(null, "mon", "k8s", DatasourceType.PROMETHEUS, "Active",
                "p", null, Map.of(), null, null, null, null);
        when(datasourceService.toPrometheusDatasource(prometheus)).thenReturn(ds);

        deliver(opened.get(6), Watcher.Action.ADDED, prometheus);
        deliver(opened.get(6), Watcher.Action.DELETED, prometheus);
        deliver(opened.get(7), Watcher.Action.DELETED, prometheus);

        verify(repository).upsertDatasource(ds);
        verify(repository).deleteDatasource("mon", DatasourceType.PROMETHEUS, "k8s");
        verify(repository).deleteDatasource("mon", DatasourceType.PROMETHEUS_RULE, "k8s");
    }

    // ---------------------------------------------------------------------------------------
    // Shutdown
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("shutdown closes every watch and does not reconnect")
    void shutdownClosesAllWatches() throws Exception {
        startAndAwaitSync();
        List<OpenedWatch> snapshot = new ArrayList<>(opened);

        watcher.stop();

        snapshot.forEach(w -> verify(w.watch()).close());
        Thread.sleep(150);
        verify(inventoryService, times(1)).syncAll();
        assertThat(opened).hasSameSizeAs(snapshot);
    }

    @Test
    @DisplayName("a watch closing because of shutdown does not trigger a reconnect")
    void closeDuringShutdownIsNotAReconnect() throws Exception {
        startAndAwaitSync();

        watcher.stop();
        namespaces().watcher().onClose();
        Thread.sleep(100);

        verify(inventoryService, times(1)).syncAll();
    }
}
