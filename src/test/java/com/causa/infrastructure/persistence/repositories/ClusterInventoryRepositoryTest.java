package com.causa.infrastructure.persistence.repositories;

import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterDatasource.Endpoint;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.domain.ClusterWorkload.Container;
import com.causa.core.ports.ClusterInventoryRepository;
import com.causa.infrastructure.persistence.entity.ClusterDatasourceEntity;
import com.causa.infrastructure.persistence.entity.ClusterNamespaceEntity;
import com.causa.infrastructure.persistence.entity.ClusterWorkloadEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Integration tests against the Flyway-migrated schema (Dev Services PostgreSQL). No
 * {@code @TestTransaction}: concurrency and purge behaviour need real commits, so each test starts
 * from empty tables.
 */
@QuarkusTest
@DisplayName("ClusterInventoryRepository — Panache implementation on PostgreSQL")
class ClusterInventoryRepositoryTest {

    private static final OffsetDateTime K8S_CREATED = OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC);

    @Inject
    ClusterInventoryRepository repository;

    @BeforeEach
    void cleanTables() {
        QuarkusTransaction.requiringNew().run(() -> {
            ClusterNamespaceEntity.deleteAll();
            ClusterWorkloadEntity.deleteAll();
            ClusterDatasourceEntity.deleteAll();
        });
    }

    private static ClusterNamespace namespace(String name, String status) {
        return new ClusterNamespace(null, name, status, "Application", K8S_CREATED, Map.of("team", "a"),
            null, null, null);
    }

    private static ClusterWorkload workload(String ns, WorkloadType kind, String name, String status) {
        return new ClusterWorkload(null, ns, name, kind, null, status, 3, 2, 1, K8S_CREATED,
            Map.of("app", name),
            List.of(new Container("app", "img:1", true, 2, Map.of("cpu", "100m"), Map.of("cpu", "1"))),
            List.of(name + "-0", name + "-1"), null, null, null);
    }

    private static ClusterDatasource datasource(String ns, DatasourceType type, String name, String status) {
        return new ClusterDatasource(null, ns, name, type, status, "prometheus-operator",
            new Endpoint(name, ns, 9090, "TCP", "10.0.0.5", null, "http://" + name + "." + ns + ".svc:9090"),
            Map.of("app", name), K8S_CREATED, null, null, null);
    }

    @Nested
    @DisplayName("upsert")
    class Upsert {

        @Test
        @DisplayName("namespace: insert generates an id, DB fills last_seen_at and all fields round-trip")
        void namespaceInsert() {
            repository.upsertNamespace(namespace("shop", "Active"));

            List<ClusterNamespace> all = repository.findNamespaces();

            assertThat(all).hasSize(1);
            ClusterNamespace saved = all.get(0);
            assertThat(saved.id()).startsWith("clu_nsp_").hasSize(24);
            assertThat(saved.name()).isEqualTo("shop");
            assertThat(saved.status()).isEqualTo("Active");
            assertThat(saved.category()).isEqualTo("Application");
            assertThat(saved.k8sCreatedAt()).isEqualTo(K8S_CREATED);
            assertThat(saved.labels()).containsExactly(Map.entry("team", "a"));
            assertThat(saved.lastSeenAt()).isNotNull();
            assertThat(saved.createdAt()).isNotNull();
            assertThat(saved.updatedAt()).isNotNull();
        }

        @Test
        @DisplayName("namespace: repeating the same upsert is idempotent")
        void namespaceIdempotent() {
            repository.upsertNamespace(namespace("shop", "Active"));
            repository.upsertNamespace(namespace("shop", "Active"));
            repository.upsertNamespace(namespace("shop", "Active"));

            assertThat(repository.findNamespaces()).hasSize(1);
        }

        @Test
        @DisplayName("namespace: update in place keeps id and created_at, refreshes data, last_seen_at and updated_at")
        void namespaceUpdateInPlace() {
            repository.upsertNamespace(namespace("shop", "Active"));
            ClusterNamespace first = repository.findNamespaces().get(0);

            repository.upsertNamespace(new ClusterNamespace(null, "shop", "Terminating", "System", null,
                Map.of("team", "b"), null, null, null));

            List<ClusterNamespace> all = repository.findNamespaces();
            assertThat(all).hasSize(1);
            ClusterNamespace second = all.get(0);
            assertThat(second.id()).isEqualTo(first.id());
            assertThat(second.createdAt()).isEqualTo(first.createdAt());
            assertThat(second.status()).isEqualTo("Terminating");
            assertThat(second.category()).isEqualTo("System");
            assertThat(second.k8sCreatedAt()).isNull();
            assertThat(second.labels()).containsExactly(Map.entry("team", "b"));
            assertThat(second.lastSeenAt()).isAfter(first.lastSeenAt());
            assertThat(second.updatedAt()).isAfter(first.updatedAt());
        }

        @Test
        @DisplayName("namespace: an id carried by the domain object never replaces the stored id")
        void namespaceExistingIdWins() {
            repository.upsertNamespace(namespace("shop", "Active"));
            String storedId = repository.findNamespaces().get(0).id();

            repository.upsertNamespace(new ClusterNamespace("clu_nsp_zzzzzzzzzzzzzzzz", "shop", "Active",
                "Application", null, null, null, null, null));

            assertThat(repository.findNamespaces()).singleElement()
                .extracting(ClusterNamespace::id).isEqualTo(storedId);
        }

        @Test
        @DisplayName("namespace: an explicit id is used on insert")
        void namespaceExplicitIdOnInsert() {
            repository.upsertNamespace(new ClusterNamespace("clu_nsp_0123456789abcdef", "shop", "Active",
                "Application", null, null, null, null, null));

            assertThat(repository.findNamespaces()).singleElement()
                .extracting(ClusterNamespace::id).isEqualTo("clu_nsp_0123456789abcdef");
        }

        @Test
        @DisplayName("namespace: empty labels are stored as {} and read back empty")
        void namespaceEmptyLabels() {
            repository.upsertNamespace(new ClusterNamespace(null, "bare", "Active", "System", null, null,
                null, null, null));

            ClusterNamespace saved = repository.findNamespaces().get(0);
            assertThat(saved.labels()).isEmpty();
            assertThat(saved.k8sCreatedAt()).isNull();
        }

        @Test
        @DisplayName("workload: insert and update in place on (namespace, kind, api_group, name)")
        void workloadInsertAndUpdate() {
            repository.upsertWorkload(workload("shop", WorkloadType.DEPLOYMENT, "cart", "Healthy"));
            ClusterWorkload first = repository.findWorkloads("shop", null).get(0);

            assertThat(first.id()).startsWith("clu_wkl_").hasSize(24);
            assertThat(first.apiGroup()).isEqualTo("apps");
            assertThat(first.containers()).hasSize(1);
            assertThat(first.containers().get(0).restartCount()).isEqualTo(2);
            assertThat(first.podNames()).containsExactly("cart-0", "cart-1");

            repository.upsertWorkload(new ClusterWorkload(null, "shop", "cart", WorkloadType.DEPLOYMENT, null,
                "Degraded", 5, 1, 1, K8S_CREATED, Map.of("app", "cart2"), List.of(), List.of("cart-9"),
                null, null, null));

            List<ClusterWorkload> all = repository.findWorkloads("shop", null);
            assertThat(all).hasSize(1);
            ClusterWorkload second = all.get(0);
            assertThat(second.id()).isEqualTo(first.id());
            assertThat(second.createdAt()).isEqualTo(first.createdAt());
            assertThat(second.status()).isEqualTo("Degraded");
            assertThat(second.desiredReplicas()).isEqualTo(5);
            assertThat(second.readyReplicas()).isEqualTo(1);
            assertThat(second.labels()).containsExactly(Map.entry("app", "cart2"));
            assertThat(second.containers()).isEmpty();
            assertThat(second.podNames()).containsExactly("cart-9");
            assertThat(second.lastSeenAt()).isAfter(first.lastSeenAt());
        }

        @Test
        @DisplayName("workload: same name under different kinds or api groups are distinct rows")
        void workloadIdentityIncludesKindAndApiGroup() {
            repository.upsertWorkload(workload("shop", WorkloadType.DEPLOYMENT, "cart", "Healthy"));
            repository.upsertWorkload(workload("shop", WorkloadType.STATEFULSET, "cart", "Healthy"));
            repository.upsertWorkload(workload("shop", WorkloadType.DEPLOYMENTCONFIG, "cart", "Healthy"));
            repository.upsertWorkload(workload("shop", WorkloadType.POD, "cart", "Running"));

            List<ClusterWorkload> all = repository.findWorkloads("shop", null);
            assertThat(all).hasSize(4);
            assertThat(all).extracting(ClusterWorkload::apiGroup)
                .containsExactlyInAnyOrder("apps", "apps", "apps.openshift.io", "");
        }

        @Test
        @DisplayName("datasource: insert and update in place, endpoint JSONB round-trips")
        void datasourceInsertAndUpdate() {
            repository.upsertDatasource(datasource("monitoring", DatasourceType.PROMETHEUS, "prom", "Active"));
            ClusterDatasource first = repository.findDatasources().get(0);

            assertThat(first.id()).startsWith("clu_dts_").hasSize(24);
            assertThat(first.endpoint()).isEqualTo(new Endpoint("prom", "monitoring", 9090, "TCP", "10.0.0.5",
                null, "http://prom.monitoring.svc:9090"));

            repository.upsertDatasource(new ClusterDatasource(null, "monitoring", "prom", DatasourceType.PROMETHEUS,
                "Inactive", null, null, Map.of(), null, null, null, null));

            List<ClusterDatasource> all = repository.findDatasources();
            assertThat(all).hasSize(1);
            ClusterDatasource second = all.get(0);
            assertThat(second.id()).isEqualTo(first.id());
            assertThat(second.status()).isEqualTo("Inactive");
            assertThat(second.provider()).isNull();
            assertThat(second.endpoint()).isNull();
            assertThat(second.labels()).isEmpty();
            assertThat(second.lastSeenAt()).isAfter(first.lastSeenAt());
        }

        @Test
        @DisplayName("datasource: same name under different types are distinct rows")
        void datasourceIdentityIncludesType() {
            repository.upsertDatasource(datasource("monitoring", DatasourceType.PROMETHEUS, "main", "Active"));
            repository.upsertDatasource(datasource("monitoring", DatasourceType.ALERTMANAGER, "main", "Active"));

            assertThat(repository.findDatasources()).hasSize(2);
        }

        @Test
        @DisplayName("bulk: inserts new rows and updates existing ones in one call; later duplicate wins")
        void bulkUpsert() {
            repository.upsertNamespace(namespace("a", "Active"));

            repository.upsertNamespaces(List.of(
                namespace("c", "Active"),
                namespace("a", "Terminating"),
                namespace("b", "Active"),
                namespace("b", "Terminating")));

            List<ClusterNamespace> all = repository.findNamespaces();
            assertThat(all).extracting(ClusterNamespace::name).containsExactly("a", "b", "c");
            assertThat(all).extracting(ClusterNamespace::status)
                .containsExactly("Terminating", "Terminating", "Active");
        }

        @Test
        @DisplayName("bulk: batches larger than the internal batch size are written completely")
        void bulkLargerThanBatchSize() {
            List<ClusterWorkload> workloads = new ArrayList<>();
            for (int i = 0; i < 1200; i++) {
                workloads.add(workload("big", WorkloadType.DEPLOYMENT, String.format("w-%04d", i), "Healthy"));
            }

            repository.upsertWorkloads(workloads);

            assertThat(repository.findWorkloads("big", null)).hasSize(1200);
        }

        @Test
        @DisplayName("bulk: empty or null collections are no-ops")
        void bulkEmpty() {
            repository.upsertNamespaces(List.of());
            repository.upsertNamespaces(null);
            repository.upsertWorkloads(List.of());
            repository.upsertDatasources(List.of());

            assertThat(repository.findNamespaces()).isEmpty();
            assertThat(repository.findWorkloads(null, null)).isEmpty();
            assertThat(repository.findDatasources()).isEmpty();
        }

        @Test
        @DisplayName("single-row upserts reject null")
        void rejectsNull() {
            assertThatNullPointerException().isThrownBy(() -> repository.upsertNamespace(null));
            assertThatNullPointerException().isThrownBy(() -> repository.upsertWorkload(null));
            assertThatNullPointerException().isThrownBy(() -> repository.upsertDatasource(null));
        }
    }

    @Nested
    @DisplayName("concurrent upserts to the same key")
    class Concurrency {

        private static final int THREADS = 8;
        private static final int ROUNDS = 25;

        private void hammer(Callable<Void> task) throws Exception {
            ExecutorService pool = Executors.newFixedThreadPool(THREADS);
            try {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Void>> futures = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    futures.add(pool.submit(() -> {
                        start.await();
                        for (int i = 0; i < ROUNDS; i++) {
                            task.call();
                        }
                        return null;
                    }));
                }
                start.countDown();
                for (Future<Void> f : futures) {
                    f.get(60, TimeUnit.SECONDS); // rethrows any upsert failure
                }
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        @DisplayName("namespaces: no duplicates, no errors")
        void namespaces() throws Exception {
            hammer(() -> {
                repository.upsertNamespace(namespace("hot", "Active"));
                return null;
            });

            assertThat(repository.findNamespaces()).hasSize(1);
        }

        @Test
        @DisplayName("workloads: no duplicates, no errors")
        void workloads() throws Exception {
            hammer(() -> {
                repository.upsertWorkload(workload("hot", WorkloadType.DEPLOYMENT, "cart", "Healthy"));
                return null;
            });

            assertThat(repository.findWorkloads("hot", null)).hasSize(1);
        }

        @Test
        @DisplayName("datasources: no duplicates, no errors")
        void datasources() throws Exception {
            hammer(() -> {
                repository.upsertDatasource(datasource("hot", DatasourceType.PROMETHEUS, "prom", "Active"));
                return null;
            });

            assertThat(repository.findDatasources()).hasSize(1);
        }

        @Test
        @DisplayName("overlapping bulk upserts in different input order do not deadlock")
        void overlappingBulkUpserts() throws Exception {
            List<ClusterNamespace> forward = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                forward.add(namespace(String.format("ns-%02d", i), "Active"));
            }
            List<ClusterNamespace> backward = new ArrayList<>(forward).reversed();

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<?>> futures = new ArrayList<>();
                for (List<ClusterNamespace> batch : List.of(forward, backward)) {
                    futures.add(pool.submit(() -> {
                        try {
                            start.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                        for (int i = 0; i < ROUNDS; i++) {
                            repository.upsertNamespaces(batch);
                        }
                    }));
                }
                start.countDown();
                for (Future<?> f : futures) {
                    f.get(60, TimeUnit.SECONDS);
                }
            } finally {
                pool.shutdownNow();
            }

            assertThat(repository.findNamespaces()).hasSize(50);
        }
    }

    @Nested
    @DisplayName("queries")
    class Queries {

        @BeforeEach
        void seed() {
            repository.upsertNamespaces(List.of(namespace("zeta", "Active"), namespace("alpha", "Active")));
            repository.upsertWorkloads(List.of(
                workload("alpha", WorkloadType.DEPLOYMENT, "web", "Healthy"),
                workload("alpha", WorkloadType.STATEFULSET, "db", "Healthy"),
                workload("alpha", WorkloadType.POD, "debug", "Running"),
                workload("zeta", WorkloadType.DEPLOYMENT, "api", "Healthy"),
                workload("zeta", WorkloadType.CRONJOB, "nightly", "Active")));
            repository.upsertDatasources(List.of(
                datasource("zeta", DatasourceType.GRAFANA, "dash", "Active"),
                datasource("alpha", DatasourceType.PROMETHEUS, "prom", "Active")));
        }

        @Test
        @DisplayName("namespaces are ordered by name")
        void namespacesOrdered() {
            assertThat(repository.findNamespaces()).extracting(ClusterNamespace::name)
                .containsExactly("alpha", "zeta");
        }

        @Test
        @DisplayName("workloads: no filter returns everything")
        void workloadsUnfiltered() {
            assertThat(repository.findWorkloads(null, null)).hasSize(5);
            assertThat(repository.findWorkloads("  ", null)).hasSize(5);
        }

        @Test
        @DisplayName("workloads: filter by namespace")
        void workloadsByNamespace() {
            assertThat(repository.findWorkloads("alpha", null)).extracting(ClusterWorkload::name)
                .containsExactlyInAnyOrder("web", "db", "debug");
            assertThat(repository.findWorkloads("missing", null)).isEmpty();
        }

        @Test
        @DisplayName("workloads: filter by workload type")
        void workloadsByType() {
            assertThat(repository.findWorkloads(null, WorkloadType.DEPLOYMENT)).extracting(ClusterWorkload::name)
                .containsExactlyInAnyOrder("web", "api");
            assertThat(repository.findWorkloads(null, WorkloadType.DAEMONSET)).isEmpty();
        }

        @Test
        @DisplayName("workloads: filter by namespace and workload type")
        void workloadsByNamespaceAndType() {
            assertThat(repository.findWorkloads("zeta", WorkloadType.DEPLOYMENT)).extracting(ClusterWorkload::name)
                .containsExactly("api");
            assertThat(repository.findWorkloads("zeta", WorkloadType.STATEFULSET)).isEmpty();
        }

        @Test
        @DisplayName("workloads are ordered by namespace, kind (alphabetical enum name), name")
        void workloadsOrdered() {
            assertThat(repository.findWorkloads(null, null)).extracting(ClusterWorkload::name)
                .containsExactly("web", "debug", "db", "nightly", "api");
        }

        @Test
        @DisplayName("datasources are ordered by namespace, type, name")
        void datasourcesOrdered() {
            assertThat(repository.findDatasources()).extracting(ClusterDatasource::name)
                .containsExactly("prom", "dash");
        }
    }

    @Nested
    @DisplayName("delete by natural key")
    class Delete {

        @Test
        @DisplayName("namespace: deletes the row once, then reports false")
        void deletesNamespace() {
            repository.upsertNamespaces(List.of(namespace("a", "Active"), namespace("b", "Active")));

            assertThat(repository.deleteNamespace("a")).isTrue();
            assertThat(repository.deleteNamespace("a")).isFalse();
            assertThat(repository.findNamespaces()).extracting(ClusterNamespace::name).containsExactly("b");
        }

        @Test
        @DisplayName("workload: matches namespace, kind and name only")
        void deletesWorkload() {
            repository.upsertWorkloads(List.of(
                workload("shop", WorkloadType.DEPLOYMENT, "cart", "Healthy"),
                workload("shop", WorkloadType.STATEFULSET, "cart", "Healthy"),
                workload("other", WorkloadType.DEPLOYMENT, "cart", "Healthy")));

            assertThat(repository.deleteWorkload("shop", WorkloadType.DEPLOYMENT, "cart")).isTrue();
            assertThat(repository.deleteWorkload("shop", WorkloadType.DEPLOYMENT, "cart")).isFalse();

            assertThat(repository.findWorkloads(null, null))
                .extracting(w -> w.namespace() + "/" + w.kind() + "/" + w.name())
                .containsExactlyInAnyOrder("shop/STATEFULSET/cart", "other/DEPLOYMENT/cart");
        }

        @Test
        @DisplayName("datasource: matches namespace, type and name only")
        void deletesDatasource() {
            repository.upsertDatasources(List.of(
                datasource("monitoring", DatasourceType.PROMETHEUS, "main", "Active"),
                datasource("monitoring", DatasourceType.ALERTMANAGER, "main", "Active")));

            assertThat(repository.deleteDatasource("monitoring", DatasourceType.PROMETHEUS, "main")).isTrue();
            assertThat(repository.deleteDatasource("monitoring", DatasourceType.PROMETHEUS, "main")).isFalse();

            assertThat(repository.findDatasources()).extracting(ClusterDatasource::type)
                .containsExactly(DatasourceType.ALERTMANAGER);
        }
    }

    @Nested
    @DisplayName("purge by last_seen_at marker")
    class Purge {

        @Test
        @DisplayName("database clock moves forward")
        void databaseClockAdvances() {
            OffsetDateTime first = repository.databaseClock();
            OffsetDateTime second = repository.databaseClock();

            assertThat(first).isNotNull();
            assertThat(second).isAfterOrEqualTo(first);
        }

        @Test
        @DisplayName("keeps rows seen after the marker and removes older ones, in every table")
        void purgesOnlyRowsOlderThanMarker() {
            repository.upsertNamespaces(List.of(namespace("old-ns", "Active"), namespace("kept-ns", "Active")));
            repository.upsertWorkloads(List.of(
                workload("p", WorkloadType.DEPLOYMENT, "old-wl", "Healthy"),
                workload("p", WorkloadType.DEPLOYMENT, "kept-wl", "Healthy")));
            repository.upsertDatasources(List.of(
                datasource("p", DatasourceType.PROMETHEUS, "old-ds", "Active"),
                datasource("p", DatasourceType.PROMETHEUS, "kept-ds", "Active")));

            OffsetDateTime marker = repository.databaseClock();

            repository.upsertNamespace(namespace("kept-ns", "Active"));
            repository.upsertWorkload(workload("p", WorkloadType.DEPLOYMENT, "kept-wl", "Healthy"));
            repository.upsertDatasource(datasource("p", DatasourceType.PROMETHEUS, "kept-ds", "Active"));
            repository.upsertNamespace(namespace("new-ns", "Active"));

            assertThat(repository.deleteNamespacesNotSeenSince(marker)).isEqualTo(1);
            assertThat(repository.deleteWorkloadsNotSeenSince(marker)).isEqualTo(1);
            assertThat(repository.deleteDatasourcesNotSeenSince(marker)).isEqualTo(1);

            assertThat(repository.findNamespaces()).extracting(ClusterNamespace::name)
                .containsExactly("kept-ns", "new-ns");
            assertThat(repository.findWorkloads(null, null)).extracting(ClusterWorkload::name)
                .containsExactly("kept-wl");
            assertThat(repository.findDatasources()).extracting(ClusterDatasource::name)
                .containsExactly("kept-ds");
        }

        @Test
        @DisplayName("keeps a row upserted by a transaction that began before the marker but committed after it")
        void keepsRowFromTransactionOpenedBeforeMarker() throws Exception {
            repository.upsertNamespace(namespace("stale-ns", "Active"));

            CountDownLatch txStarted = new CountDownLatch(1);
            CountDownLatch markerTaken = new CountDownLatch(1);
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<?> slowWriter = pool.submit(() -> QuarkusTransaction.requiringNew().run(() -> {
                    // Transaction is open (now() frozen) before the marker is taken
                    repository.findNamespaces();
                    txStarted.countDown();
                    try {
                        if (!markerTaken.await(30, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("marker was never taken");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    repository.upsertNamespace(namespace("late-ns", "Active"));
                }));

                assertThat(txStarted.await(30, TimeUnit.SECONDS)).isTrue();
                OffsetDateTime marker = repository.databaseClock();
                markerTaken.countDown();
                slowWriter.get(30, TimeUnit.SECONDS);

                repository.deleteNamespacesNotSeenSince(marker);

                // last_seen_at uses clock_timestamp(), so the late row survives
                assertThat(repository.findNamespaces()).extracting(ClusterNamespace::name)
                    .containsExactly("late-ns");
            } finally {
                markerTaken.countDown();
                pool.shutdownNow();
            }
        }

        @Test
        @DisplayName("rejects a null marker")
        void rejectsNullMarker() {
            assertThatNullPointerException().isThrownBy(() -> repository.deleteNamespacesNotSeenSince(null));
            assertThatNullPointerException().isThrownBy(() -> repository.deleteWorkloadsNotSeenSince(null));
            assertThatNullPointerException().isThrownBy(() -> repository.deleteDatasourcesNotSeenSince(null));
        }
    }
}
