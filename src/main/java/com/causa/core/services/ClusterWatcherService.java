package com.causa.core.services;

import com.causa.common.constants.InventoryConstants.DatasourceLabel;
import com.causa.common.constants.InventoryConstants.WatcherBackoff;
import com.causa.common.logging.CausaLogger;
import com.causa.common.logging.LogMessages;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.ports.ClusterInventoryRepository;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.StatefulSet;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.Watch;
import io.fabric8.kubernetes.client.Watcher;
import io.fabric8.kubernetes.client.WatcherException;
import io.fabric8.kubernetes.client.dsl.Watchable;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Cluster Watcher Service
 *
 * <p>Keeps the PostgreSQL inventory cache in step with the cluster. Disabled entirely when
 * {@code causa.inventory.enable-watcher=false}: nothing starts, not even the initial sync, and
 * {@code ?refresh=true} is then the only way to populate the cache.
 *
 * <p><b>Lifecycle:</b> on startup a background virtual thread repeats one cycle — <i>open all
 * watches, then {@link ClusterInventoryService#syncAll() sync}, then wait until a watch closes</i>.
 * Watches are opened before the sync so a change made between listing and watching cannot be missed;
 * events that arrive during the sync are upserted straight away. A watch closing for any reason
 * (error or clean close) ends the cycle: all watches are closed and, after a backoff, the cycle runs
 * again, which re-syncs everything missed while disconnected. A failed cycle is retried the same way.
 * Backoff doubles up to {@link WatcherBackoff#MAX} and resets once a cycle stayed healthy that long.
 *
 * <p><b>Events:</b> {@code ADDED} and {@code MODIFIED} upsert, {@code DELETED} deletes by natural key,
 * using the per-resource mappers of the discovery services — no mapping logic lives here. The watcher
 * never purges: only a complete, successful {@code syncAll()} does, so a failure can never empty the
 * cache. Each event is logged. Running several replicas is safe because upserts are idempotent.
 *
 * <p><b>Watched resources:</b> Namespaces, Deployments, StatefulSets, Pods, and the datasource
 * resources (Services, ConfigMaps labeled {@code causa.io/datasource=true}, and the Prometheus
 * Operator CRDs, whose watches fail soft when the CRDs are absent). Other workload kinds are only
 * refreshed by a sync.
 *
 * <p><b>Pods:</b> restart counts and pod names come from pods, so pods are watched to keep them
 * fresh. A standalone pod is persisted as a workload of its own. A pod owned by a controller marks
 * its namespace dirty, and one debounced refresh then re-maps the namespace's Deployments and
 * StatefulSets — so a burst of pod events costs a single refresh instead of one per event.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class ClusterWatcherService {

    private static final CausaLogger log = CausaLogger.getLogger(ClusterWatcherService.class);

    private static final Duration POD_REFRESH_DEBOUNCE = Duration.ofSeconds(5);
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(5);

    private final KubernetesClient kubernetesClient;
    private final ClusterInventoryRepository repository;
    private final ClusterInventoryService inventoryService;
    private final NamespaceDiscoveryService namespaceService;
    private final WorkloadDiscoveryService workloadService;
    private final DatasourceDiscoveryService datasourceService;
    private final boolean enabled;

    // Not final so tests can shorten them.
    Duration initialBackoff = WatcherBackoff.INITIAL;
    Duration maxBackoff = WatcherBackoff.MAX;
    Duration podRefreshDebounce = POD_REFRESH_DEBOUNCE;

    private final Set<String> dirtyNamespaces = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService podRefreshScheduler =
            Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("cluster-pod-refresh").factory());

    private volatile boolean stopped;
    private volatile Session session;
    private volatile Thread loopThread;

    @Inject
    public ClusterWatcherService(KubernetesClient kubernetesClient,
                                 ClusterInventoryRepository repository,
                                 ClusterInventoryService inventoryService,
                                 NamespaceDiscoveryService namespaceService,
                                 WorkloadDiscoveryService workloadService,
                                 DatasourceDiscoveryService datasourceService,
                                 @ConfigProperty(name = "causa.inventory.enable-watcher") boolean enabled) {
        this.kubernetesClient = kubernetesClient;
        this.repository = repository;
        this.inventoryService = inventoryService;
        this.namespaceService = namespaceService;
        this.workloadService = workloadService;
        this.datasourceService = datasourceService;
        this.enabled = enabled;
    }

    void onStart(@Observes StartupEvent event) {
        start();
    }

    void onStop(@Observes ShutdownEvent event) {
        stop();
    }

    /** Starts the background watcher thread, unless the watcher is disabled by configuration. */
    synchronized void start() {
        if (!enabled) {
            log.info(LogMessages.Inventory.WATCHER_DISABLED).log();
            return;
        }
        if (loopThread != null) {
            return;
        }
        log.info(LogMessages.Inventory.WATCHER_STARTING).log();
        loopThread = Thread.ofVirtual().name("cluster-watcher").start(this::run);
    }

    /** Closes all watches and stops the background thread. */
    synchronized void stop() {
        if (!stopped) {
            stopped = true;
            log.info(LogMessages.Inventory.WATCHER_STOPPING).log();
            Session current = session;
            if (current != null) {
                current.close();
            }
            podRefreshScheduler.shutdownNow();
            Thread thread = loopThread;
            if (thread != null) {
                thread.interrupt();
                try {
                    thread.join(SHUTDOWN_WAIT);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            log.info(LogMessages.Inventory.WATCHER_STOPPED).log();
        }
    }

    // ------------------------------------------------------------------------------------------
    // Watch / sync cycle
    // ------------------------------------------------------------------------------------------

    void run() {
        Duration backoff = initialBackoff;
        while (!stopped) {
            Session current = new Session();
            session = current;
            long startedNanos = System.nanoTime();
            try {
                openWatches(current);
                inventoryService.syncAll();
                log.info(LogMessages.Inventory.WATCHER_STARTED).log();
                current.lost.await();
                log.warn(LogMessages.Inventory.WATCHER_CLOSED).log();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                if (!stopped) {
                    log.error(LogMessages.Inventory.WATCHER_START_FAILED)
                            .field("errorType", e.getClass().getSimpleName())
                            .exception(e)
                            .log();
                }
            } finally {
                current.close();
            }
            if (stopped) {
                return;
            }

            if (Duration.ofNanos(System.nanoTime() - startedNanos).compareTo(maxBackoff) >= 0) {
                backoff = initialBackoff;
            }
            log.info(LogMessages.Inventory.WATCHER_RECONNECTING)
                    .field("backoffMs", backoff.toMillis())
                    .log();
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            backoff = backoff.multipliedBy(2).compareTo(maxBackoff) > 0 ? maxBackoff : backoff.multipliedBy(2);
        }
    }

    private void openWatches(Session s) {
        watch(s, kubernetesClient.namespaces(),
                ns -> repository.upsertNamespace(namespaceService.toClusterNamespace(ns)),
                ns -> repository.deleteNamespace(name(ns)));

        watch(s, kubernetesClient.apps().deployments().inAnyNamespace(),
                d -> repository.upsertWorkload(workloadService.toClusterWorkload(d, podsOf(d))),
                d -> repository.deleteWorkload(namespace(d), WorkloadType.DEPLOYMENT, name(d)));

        watch(s, kubernetesClient.apps().statefulSets().inAnyNamespace(),
                sts -> repository.upsertWorkload(workloadService.toClusterWorkload(sts, podsOf(sts))),
                sts -> repository.deleteWorkload(namespace(sts), WorkloadType.STATEFULSET, name(sts)));

        watch(s, kubernetesClient.pods().inAnyNamespace(), this::onPodUpserted, this::onPodDeleted);

        watch(s, kubernetesClient.services().inAnyNamespace(),
                svc -> datasourceService.toClusterDatasource(svc).ifPresent(repository::upsertDatasource),
                svc -> datasourceService.toClusterDatasource(svc)
                        .ifPresent(d -> repository.deleteDatasource(d.namespace(), d.type(), d.name())));

        // A ConfigMap that loses its label arrives as DELETED without the label, so a delete must
        // not depend on it.
        watch(s, kubernetesClient.configMaps().inAnyNamespace()
                        .withLabel(DatasourceLabel.KEY, DatasourceLabel.VALUE),
                cm -> datasourceService.toClusterDatasource(cm).ifPresent(repository::upsertDatasource),
                cm -> repository.deleteDatasource(namespace(cm), DatasourceType.CONFIGMAP_DATASOURCE, name(cm)));

        openPrometheusOperatorWatches(s);
    }

    /** The Prometheus Operator CRDs are optional, and a failure here must not stop the other watches. */
    private void openPrometheusOperatorWatches(Session s) {
        try {
            if (!kubernetesClient.hasApiGroup(DatasourceDiscoveryService.PROMETHEUS_OPERATOR_API_GROUP, false)) {
                log.debug(LogMessages.Inventory.CRD_QUERY_SKIPPED).log();
                return;
            }
            watch(s, kubernetesClient.genericKubernetesResources(
                            DatasourceDiscoveryService.PROMETHEUS_OPERATOR_API_VERSION,
                            DatasourceDiscoveryService.PROMETHEUS_KIND).inAnyNamespace(),
                    p -> repository.upsertDatasource(datasourceService.toPrometheusDatasource(p)),
                    p -> repository.deleteDatasource(namespace(p), DatasourceType.PROMETHEUS, name(p)));
            watch(s, kubernetesClient.genericKubernetesResources(
                            DatasourceDiscoveryService.PROMETHEUS_OPERATOR_API_VERSION,
                            DatasourceDiscoveryService.PROMETHEUS_RULE_KIND).inAnyNamespace(),
                    r -> repository.upsertDatasource(datasourceService.toPrometheusRuleDatasource(r)),
                    r -> repository.deleteDatasource(namespace(r), DatasourceType.PROMETHEUS_RULE, name(r)));
        } catch (RuntimeException e) {
            log.warn(LogMessages.Inventory.CRD_QUERY_SKIPPED)
                    .field("errorType", e.getClass().getSimpleName())
                    .field("message", e.getMessage())
                    .log();
        }
    }

    private <T extends HasMetadata> void watch(Session s, Watchable<T> source,
                                               Consumer<T> onUpserted, Consumer<T> onDeleted) {
        s.add(source.watch(new Watcher<T>() {
            @Override
            public void eventReceived(Action action, T resource) {
                handle(action, resource, onUpserted, onDeleted);
            }

            @Override
            public void onClose(WatcherException cause) {
                s.lost(cause);
            }

            @Override
            public void onClose() {
                s.lost(null);
            }
        }));
    }

    // ------------------------------------------------------------------------------------------
    // Event handling
    // ------------------------------------------------------------------------------------------

    private <T extends HasMetadata> void handle(Watcher.Action action, T resource,
                                                Consumer<T> onUpserted, Consumer<T> onDeleted) {
        boolean isPod = resource instanceof Pod;
        // Pods are by far the busiest resource; their events are logged at debug.
        var received = isPod
                ? log.debug(LogMessages.Inventory.WATCH_EVENT_RECEIVED)
                : log.info(LogMessages.Inventory.WATCH_EVENT_RECEIVED);
        received.field("action", action.name())
                .field("kind", resource.getKind())
                .field("namespace", namespace(resource))
                .field("name", name(resource))
                .log();

        try {
            switch (action) {
                case ADDED, MODIFIED -> onUpserted.accept(resource);
                case DELETED -> onDeleted.accept(resource);
                default -> {
                    return; // BOOKMARK and ERROR carry nothing to persist
                }
            }
            if (!isPod) {
                log.debug(LogMessages.Inventory.WATCH_EVENT_PERSISTED)
                        .field("action", action.name())
                        .field("kind", resource.getKind())
                        .field("name", name(resource))
                        .log();
            }
        } catch (RuntimeException e) {
            // Never let an exception escape into the Kubernetes client. The cache self-heals on the
            // next sync, which only purges after a complete successful discovery.
            log.error(LogMessages.Inventory.WATCH_EVENT_PERSIST_FAILED)
                    .field("action", action.name())
                    .field("kind", resource.getKind())
                    .field("namespace", namespace(resource))
                    .field("name", name(resource))
                    .field("errorType", e.getClass().getSimpleName())
                    .exception(e)
                    .log();
        }
    }

    private void onPodUpserted(Pod pod) {
        if (WorkloadDiscoveryService.isStandalone(pod)) {
            repository.upsertWorkload(workloadService.toClusterWorkload(pod));
        } else {
            markDirty(namespace(pod));
        }
    }

    private void onPodDeleted(Pod pod) {
        if (WorkloadDiscoveryService.isStandalone(pod)) {
            repository.deleteWorkload(namespace(pod), WorkloadType.POD, name(pod));
        } else {
            markDirty(namespace(pod));
        }
    }

    private void markDirty(String namespace) {
        if (dirtyNamespaces.add(namespace) && !podRefreshScheduler.isShutdown()) {
            podRefreshScheduler.schedule(() -> refreshNamespaceWorkloads(namespace),
                    podRefreshDebounce.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    /** Re-maps the namespace's Deployments and StatefulSets so restart counts and pod names are current. */
    void refreshNamespaceWorkloads(String namespace) {
        // Cleared before reading, so an event arriving mid-refresh schedules another one.
        dirtyNamespaces.remove(namespace);
        try {
            List<Pod> pods = workloadService.listPods(namespace);
            for (Deployment d : kubernetesClient.apps().deployments().inNamespace(namespace).list().getItems()) {
                repository.upsertWorkload(workloadService.toClusterWorkload(d, pods));
            }
            for (StatefulSet sts : kubernetesClient.apps().statefulSets().inNamespace(namespace).list().getItems()) {
                repository.upsertWorkload(workloadService.toClusterWorkload(sts, pods));
            }
        } catch (RuntimeException e) {
            log.error(LogMessages.Inventory.WATCH_EVENT_PERSIST_FAILED)
                    .field("kind", Pod.class.getSimpleName())
                    .field("namespace", namespace)
                    .field("errorType", e.getClass().getSimpleName())
                    .exception(e)
                    .log();
        }
    }

    private List<Pod> podsOf(HasMetadata resource) {
        return workloadService.listPods(namespace(resource));
    }

    private static String name(HasMetadata resource) {
        return resource.getMetadata().getName();
    }

    private static String namespace(HasMetadata resource) {
        return resource.getMetadata().getNamespace();
    }

    // ------------------------------------------------------------------------------------------
    // One connect cycle: the watches opened for it and the signal that one of them closed.
    // ------------------------------------------------------------------------------------------

    private static final class Session {

        private final List<Watch> watches = new CopyOnWriteArrayList<>();
        private final CountDownLatch lost = new CountDownLatch(1);
        private volatile boolean closed;

        synchronized void add(Watch watch) {
            if (closed) {
                closeQuietly(watch);
            } else {
                watches.add(watch);
            }
        }

        /** A watch closed. Ignored once this session is being closed on purpose. */
        void lost(WatcherException cause) {
            if (closed) {
                return;
            }
            if (cause != null) {
                log.warn(LogMessages.Inventory.WATCHER_CLOSED)
                        .field("errorType", cause.getClass().getSimpleName())
                        .field("message", cause.getMessage())
                        .log();
            }
            lost.countDown();
        }

        synchronized void close() {
            closed = true;
            watches.forEach(Session::closeQuietly);
            watches.clear();
        }

        private static void closeQuietly(Watch watch) {
            try {
                watch.close();
            } catch (RuntimeException e) {
                log.debug(LogMessages.Inventory.WATCHER_CLOSED)
                        .field("message", e.getMessage())
                        .log();
            }
        }
    }
}
