package com.causa.infrastructure.persistence.mappers;

import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterDatasource.Endpoint;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterNamespace;
import com.causa.core.domain.ClusterWorkload;
import com.causa.core.domain.ClusterWorkload.Container;
import com.causa.infrastructure.persistence.entity.ClusterDatasourceEntity;
import com.causa.infrastructure.persistence.entity.ClusterNamespaceEntity;
import com.causa.infrastructure.persistence.entity.ClusterWorkloadEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ClusterInventoryEntityMapper Tests")
class ClusterInventoryEntityMapperTest {

    private static final OffsetDateTime K8S_CREATED = OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC);
    private static final OffsetDateTime LAST_SEEN   = OffsetDateTime.of(2026, 2, 3, 4, 5, 6, 0, ZoneOffset.UTC);
    private static final OffsetDateTime CREATED     = OffsetDateTime.of(2026, 3, 4, 5, 6, 7, 0, ZoneOffset.UTC);
    private static final OffsetDateTime UPDATED     = OffsetDateTime.of(2026, 4, 5, 6, 7, 8, 0, ZoneOffset.UTC);

    @Test
    @DisplayName("null input maps to null in both directions")
    void nullInput() {
        assertThat(ClusterInventoryEntityMapper.toEntity((ClusterNamespace) null)).isNull();
        assertThat(ClusterInventoryEntityMapper.toEntity((ClusterWorkload) null)).isNull();
        assertThat(ClusterInventoryEntityMapper.toEntity((ClusterDatasource) null)).isNull();
        assertThat(ClusterInventoryEntityMapper.toDomain((ClusterNamespaceEntity) null)).isNull();
        assertThat(ClusterInventoryEntityMapper.toDomain((ClusterWorkloadEntity) null)).isNull();
        assertThat(ClusterInventoryEntityMapper.toDomain((ClusterDatasourceEntity) null)).isNull();
    }

    @Nested
    @DisplayName("ClusterNamespace")
    class NamespaceTests {

        @Test
        @DisplayName("round-trips every field")
        void roundTrip() {
            ClusterNamespace domain = new ClusterNamespace("clu_nsp_0123456789abcdef", "shop", "Active",
                "Application", K8S_CREATED, Map.of("team", "a", "env", "prod"), LAST_SEEN, CREATED, UPDATED);

            ClusterNamespaceEntity entity = ClusterInventoryEntityMapper.toEntity(domain);

            assertThat(entity.getId()).isEqualTo("clu_nsp_0123456789abcdef");
            assertThat(entity.getLabels().get("team").asText()).isEqualTo("a");
            assertThat(ClusterInventoryEntityMapper.toDomain(entity)).isEqualTo(domain);
        }

        @Test
        @DisplayName("empty labels become a JSON object and read back empty")
        void emptyLabels() {
            ClusterNamespace domain = new ClusterNamespace(null, "ns", "Active", "System", null, null, null, null, null);

            ClusterNamespaceEntity entity = ClusterInventoryEntityMapper.toEntity(domain);

            assertThat(entity.getLabels().isObject()).isTrue();
            assertThat(entity.getLabels()).isEmpty();
            assertThat(ClusterInventoryEntityMapper.toDomain(entity)).isEqualTo(domain);
        }

        @Test
        @DisplayName("null or JSON-null labels on the entity read back as empty")
        void nullLabelsOnEntity() {
            ClusterNamespaceEntity entity = ClusterInventoryEntityMapper.toEntity(
                new ClusterNamespace(null, "ns", "Active", "System", null, null, null, null, null));

            entity.setLabels(null);
            assertThat(ClusterInventoryEntityMapper.toDomain(entity).labels()).isEmpty();

            entity.setLabels(NullNode.getInstance());
            assertThat(ClusterInventoryEntityMapper.toDomain(entity).labels()).isEmpty();
        }
    }

    @Nested
    @DisplayName("ClusterWorkload")
    class WorkloadTests {

        @Test
        @DisplayName("round-trips every field including apiGroup, containers and podNames")
        void roundTrip() {
            Container container = new Container("app", "quay.io/x/app:1.2", true, 3,
                Map.of("cpu", "100m", "memory", "128Mi"), Map.of("cpu", "500m"));
            ClusterWorkload domain = new ClusterWorkload("clu_wkl_0123456789abcdef", "shop", "cart",
                WorkloadType.DEPLOYMENTCONFIG, "apps.openshift.io", "Healthy", 3, 2, 1, K8S_CREATED,
                Map.of("app", "cart"), List.of(container, new Container("sidecar", "img", false, 0, null, null)),
                List.of("cart-1", "cart-2"), LAST_SEEN, CREATED, UPDATED);

            ClusterWorkloadEntity entity = ClusterInventoryEntityMapper.toEntity(domain);

            assertThat(entity.getApiGroup()).isEqualTo("apps.openshift.io");
            assertThat(entity.getKind()).isEqualTo(WorkloadType.DEPLOYMENTCONFIG);
            assertThat(entity.getContainers().isArray()).isTrue();
            assertThat(entity.getContainers().get(0).get("restartCount").asInt()).isEqualTo(3);
            assertThat(entity.getPodNames().isArray()).isTrue();
            assertThat(ClusterInventoryEntityMapper.toDomain(entity)).isEqualTo(domain);
        }

        @Test
        @DisplayName("core-group workload keeps the empty apiGroup (never null)")
        void coreGroupApiGroup() {
            ClusterWorkload domain = new ClusterWorkload(null, "ns", "pod-1", WorkloadType.POD, null, "Running",
                1, 1, 1, null, null, null, null, null, null, null);

            ClusterWorkloadEntity entity = ClusterInventoryEntityMapper.toEntity(domain);

            assertThat(entity.getApiGroup()).isEmpty();
            assertThat(ClusterInventoryEntityMapper.toDomain(entity)).isEqualTo(domain);
        }

        @Test
        @DisplayName("empty containers and podNames become empty JSON arrays and read back empty")
        void emptyJsonb() {
            ClusterWorkload domain = new ClusterWorkload(null, "ns", "w", WorkloadType.JOB, null, "Completed",
                0, 0, 0, null, null, null, null, null, null, null);

            ClusterWorkloadEntity entity = ClusterInventoryEntityMapper.toEntity(domain);

            assertThat(entity.getLabels().isObject()).isTrue();
            assertThat(entity.getContainers().isArray()).isTrue();
            assertThat(entity.getContainers()).isEmpty();
            assertThat(entity.getPodNames().isArray()).isTrue();
            assertThat(entity.getPodNames()).isEmpty();

            ClusterWorkload back = ClusterInventoryEntityMapper.toDomain(entity);
            assertThat(back.labels()).isEmpty();
            assertThat(back.containers()).isEmpty();
            assertThat(back.podNames()).isEmpty();
        }

        @Test
        @DisplayName("null or JSON-null containers and podNames on the entity read back as empty")
        void nullJsonbOnEntity() {
            ClusterWorkloadEntity entity = ClusterInventoryEntityMapper.toEntity(
                new ClusterWorkload(null, "ns", "w", WorkloadType.DEPLOYMENT, null, "Healthy",
                    1, 1, 1, null, null, null, null, null, null, null));

            entity.setContainers(null);
            entity.setPodNames(NullNode.getInstance());

            ClusterWorkload back = ClusterInventoryEntityMapper.toDomain(entity);
            assertThat(back.containers()).isEmpty();
            assertThat(back.podNames()).isEmpty();
        }

        @Test
        @DisplayName("malformed containers JSON is replaced by an empty list instead of failing the read")
        void malformedContainers() {
            ClusterWorkloadEntity entity = ClusterInventoryEntityMapper.toEntity(
                new ClusterWorkload(null, "ns", "w", WorkloadType.DEPLOYMENT, null, "Healthy",
                    1, 1, 1, null, null, null, List.of("p"), null, null, null));
            entity.setContainers(new ObjectMapper().createObjectNode().put("unexpected", "shape"));

            ClusterWorkload back = ClusterInventoryEntityMapper.toDomain(entity);

            assertThat(back.containers()).isEmpty();
            assertThat(back.podNames()).containsExactly("p");
        }
    }

    @Nested
    @DisplayName("ClusterDatasource")
    class DatasourceTests {

        @Test
        @DisplayName("round-trips every field including the endpoint")
        void roundTrip() {
            Endpoint endpoint = new Endpoint("prometheus", "monitoring", 9090, "TCP", "10.0.0.5", 30090,
                "http://prometheus.monitoring.svc:9090");
            ClusterDatasource domain = new ClusterDatasource("clu_dts_0123456789abcdef", "monitoring", "prometheus",
                DatasourceType.PROMETHEUS, "Active", "prometheus-operator", endpoint, Map.of("app", "prom"),
                K8S_CREATED, LAST_SEEN, CREATED, UPDATED);

            ClusterDatasourceEntity entity = ClusterInventoryEntityMapper.toEntity(domain);

            assertThat(entity.getEndpoint().get("url").asText()).isEqualTo("http://prometheus.monitoring.svc:9090");
            assertThat(ClusterInventoryEntityMapper.toDomain(entity)).isEqualTo(domain);
        }

        @Test
        @DisplayName("absent endpoint and provider stay null (SQL NULL), nullable endpoint fields survive")
        void nullEndpoint() {
            ClusterDatasource domain = new ClusterDatasource(null, "ns", "cm", DatasourceType.CONFIGMAP_DATASOURCE,
                "Active", null, null, null, null, null, null, null);

            ClusterDatasourceEntity entity = ClusterInventoryEntityMapper.toEntity(domain);

            assertThat(entity.getEndpoint()).isNull();
            assertThat(entity.getProvider()).isNull();
            assertThat(ClusterInventoryEntityMapper.toDomain(entity)).isEqualTo(domain);

            Endpoint sparse = new Endpoint("svc", "ns", null, null, null, null, null);
            ClusterDatasource withSparse = new ClusterDatasource(null, "ns", "svc", DatasourceType.GRAFANA,
                "Active", null, sparse, null, null, null, null, null);
            assertThat(ClusterInventoryEntityMapper.toDomain(ClusterInventoryEntityMapper.toEntity(withSparse)))
                .isEqualTo(withSparse);
        }

        @Test
        @DisplayName("JSON-null endpoint reads back as null")
        void jsonNullEndpoint() {
            ClusterDatasourceEntity entity = ClusterInventoryEntityMapper.toEntity(
                new ClusterDatasource(null, "ns", "cm", DatasourceType.GRAFANA, "Active", null, null, null,
                    null, null, null, null));
            entity.setEndpoint(NullNode.getInstance());

            assertThat(ClusterInventoryEntityMapper.toDomain(entity).endpoint()).isNull();
        }

        @Test
        @DisplayName("malformed endpoint JSON reads back as null instead of failing the read")
        void malformedEndpoint() {
            ClusterDatasourceEntity entity = ClusterInventoryEntityMapper.toEntity(
                new ClusterDatasource(null, "ns", "cm", DatasourceType.GRAFANA, "Active", null, null, null,
                    null, null, null, null));
            entity.setEndpoint(new ObjectMapper().createArrayNode().add("not-an-object"));

            assertThat(ClusterInventoryEntityMapper.toDomain(entity).endpoint()).isNull();
        }
    }
}
