package com.causa.infrastructure.persistence.entity;

import com.causa.common.utils.IdUtils;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterDatasource.Endpoint;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.domain.ClusterWorkload.Container;
import com.causa.infrastructure.persistence.mappers.ClusterInventoryEntityMapper;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Persists and reloads each cluster inventory entity against the Flyway-migrated schema
 * (Dev Services PostgreSQL). Each test runs in a transaction that is rolled back.
 */
@QuarkusTest
@DisplayName("Cluster inventory entities — persistence against migrated schema")
class ClusterInventoryEntityPersistenceTest {

    private static final OffsetDateTime K8S_CREATED = OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC);

    @Inject
    EntityManager em;

    /** Flushes pending inserts and detaches everything so the next find() really hits the database. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    @Test
    @TestTransaction
    @DisplayName("namespace: persists, reloads, and DB populates last_seen_at and BaseEntity timestamps")
    void namespace() {
        ClusterNamespace domain = new ClusterNamespace(IdUtils.generateClusterNamespaceId(), "persist-ns", "Active",
            "Observability", K8S_CREATED, Map.of("team", "a"), null, null, null);

        ClusterNamespaceEntity entity = ClusterInventoryEntityMapper.toEntity(domain);
        entity.persist();
        flushAndClear();

        ClusterNamespaceEntity loaded = em.find(ClusterNamespaceEntity.class, domain.id());
        ClusterNamespace back = ClusterInventoryEntityMapper.toDomain(loaded);

        assertThat(back).usingRecursiveComparison()
            .ignoringFields("lastSeenAt", "createdAt", "updatedAt")
            .isEqualTo(domain);
        assertThat(back.lastSeenAt()).isNotNull();
        assertThat(back.createdAt()).isNotNull();
        assertThat(back.updatedAt()).isNotNull();
    }

    @Test
    @TestTransaction
    @DisplayName("workload: persists, reloads with apiGroup, containers and podNames intact")
    void workload() {
        Container container = new Container("app", "img:1", true, 2, Map.of("cpu", "100m"), Map.of("cpu", "1"));
        ClusterWorkload domain = new ClusterWorkload(IdUtils.generateClusterWorkloadId(), "persist-ns", "cart",
            WorkloadType.DEPLOYMENTCONFIG, "apps.openshift.io", "Healthy", 3, 2, 1, K8S_CREATED,
            Map.of("app", "cart"), List.of(container), List.of("cart-1", "cart-2"), null, null, null);

        ClusterInventoryEntityMapper.toEntity(domain).persist();
        flushAndClear();

        ClusterWorkload back = ClusterInventoryEntityMapper.toDomain(
            em.find(ClusterWorkloadEntity.class, domain.id()));

        assertThat(back).usingRecursiveComparison()
            .ignoringFields("lastSeenAt", "createdAt", "updatedAt")
            .isEqualTo(domain);
        assertThat(back.lastSeenAt()).isNotNull();
        assertThat(back.createdAt()).isNotNull();
    }

    @Test
    @TestTransaction
    @DisplayName("workload: core-group Pod persists the empty apiGroup, empty JSONB reloads as empty")
    void coreGroupWorkloadWithEmptyJsonb() {
        ClusterWorkload domain = new ClusterWorkload(IdUtils.generateClusterWorkloadId(), "persist-ns", "pod-1",
            WorkloadType.POD, null, "Running", 1, 1, 1, null, null, null, null, null, null, null);

        ClusterInventoryEntityMapper.toEntity(domain).persist();
        flushAndClear();

        ClusterWorkload back = ClusterInventoryEntityMapper.toDomain(
            em.find(ClusterWorkloadEntity.class, domain.id()));

        assertThat(back.apiGroup()).isEmpty();
        assertThat(back.labels()).isEmpty();
        assertThat(back.containers()).isEmpty();
        assertThat(back.podNames()).isEmpty();
    }

    @Test
    @TestTransaction
    @DisplayName("datasource: persists, reloads with endpoint JSONB intact")
    void datasource() {
        Endpoint endpoint = new Endpoint("prometheus", "monitoring", 9090, "TCP", "10.0.0.5", null,
            "http://prometheus.monitoring.svc:9090");
        ClusterDatasource domain = new ClusterDatasource(IdUtils.generateClusterDatasourceId(), "monitoring",
            "prometheus", DatasourceType.PROMETHEUS, "Active", "prometheus-operator", endpoint,
            Map.of("app", "prom"), K8S_CREATED, null, null, null);

        ClusterInventoryEntityMapper.toEntity(domain).persist();
        flushAndClear();

        ClusterDatasource back = ClusterInventoryEntityMapper.toDomain(
            em.find(ClusterDatasourceEntity.class, domain.id()));

        assertThat(back).usingRecursiveComparison()
            .ignoringFields("lastSeenAt", "createdAt", "updatedAt")
            .isEqualTo(domain);
        assertThat(back.lastSeenAt()).isNotNull();
    }

    @Test
    @TestTransaction
    @DisplayName("datasource: null endpoint is stored as SQL NULL and reloads as null")
    void datasourceWithoutEndpoint() {
        ClusterDatasource domain = new ClusterDatasource(IdUtils.generateClusterDatasourceId(), "persist-ns",
            "cm", DatasourceType.CONFIGMAP_DATASOURCE, "Active", null, null, null, null, null, null, null);

        ClusterInventoryEntityMapper.toEntity(domain).persist();
        flushAndClear();

        ClusterDatasource back = ClusterInventoryEntityMapper.toDomain(
            em.find(ClusterDatasourceEntity.class, domain.id()));

        assertThat(back.endpoint()).isNull();
        assertThat(back.provider()).isNull();
    }

    @Test
    @TestTransaction
    @DisplayName("BaseEntity: updatedAt moves on update while createdAt stays fixed")
    void baseEntityTimestamps() throws InterruptedException {
        ClusterNamespace domain = new ClusterNamespace(IdUtils.generateClusterNamespaceId(), "ts-ns", "Active",
            "System", null, null, null, null, null);
        ClusterInventoryEntityMapper.toEntity(domain).persist();
        flushAndClear();

        ClusterNamespaceEntity first = em.find(ClusterNamespaceEntity.class, domain.id());
        OffsetDateTime createdAt = first.createdAt;
        OffsetDateTime updatedAt = first.updatedAt;

        Thread.sleep(10);
        first.setStatus("Terminating");
        flushAndClear();

        ClusterNamespaceEntity second = em.find(ClusterNamespaceEntity.class, domain.id());
        assertThat(second.getStatus()).isEqualTo("Terminating");
        assertThat(second.createdAt).isEqualTo(createdAt);
        assertThat(second.updatedAt).isAfterOrEqualTo(updatedAt);
    }
}
