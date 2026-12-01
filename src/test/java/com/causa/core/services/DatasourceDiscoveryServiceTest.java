package com.causa.core.services;

import com.causa.api.dto.response.DatasourceDto;
import com.causa.common.constants.InventoryConstants.DatasourceProvider;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.api.model.ConfigMapListBuilder;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.GenericKubernetesResourceBuilder;
import io.fabric8.kubernetes.api.model.GenericKubernetesResourceList;
import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.ServiceListBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.AnyNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.FilterWatchListDeletable;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link DatasourceDiscoveryService}.
 *
 * <p>The Kubernetes client is mocked with Mockito — no cluster or mock API server is needed.
 *
 * @since 0.0.8
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DatasourceDiscoveryService Tests")
class DatasourceDiscoveryServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");
    private static final String CREATED = "2026-01-07T07:30:00Z";
    private static final String OPERATOR_GROUP = "monitoring.coreos.com";
    private static final String OPERATOR_VERSION = "monitoring.coreos.com/v1";

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private KubernetesClient kubernetesClient;

    private DatasourceDiscoveryService service;

    @BeforeEach
    void setUp() {
        service = new DatasourceDiscoveryService(kubernetesClient);
        // The cluster has the Prometheus Operator and nothing else by default; tests override what they need.
        lenient().when(kubernetesClient.hasApiGroup(OPERATOR_GROUP, false)).thenReturn(true);
        stubCustomResources("Prometheus");
        stubCustomResources("PrometheusRule");
        stubServices();
        stubConfigMaps();
    }

    // ---------------------------------------------------------------------------------------
    // Stubbing helpers
    // ---------------------------------------------------------------------------------------

    private void stubCustomResources(String kind, GenericKubernetesResource... items) {
        MixedOperation operation = mock(MixedOperation.class);
        GenericKubernetesResourceList list = new GenericKubernetesResourceList();
        list.setItems(List.of(items));
        listAnyNamespace(operation, list);
        lenient().when(kubernetesClient.genericKubernetesResources(OPERATOR_VERSION, kind)).thenReturn(operation);
    }

    private void failCustomResources(String kind, RuntimeException failure) {
        MixedOperation operation = mock(MixedOperation.class);
        failListAnyNamespace(operation, failure);
        lenient().when(kubernetesClient.genericKubernetesResources(OPERATOR_VERSION, kind)).thenReturn(operation);
    }

    private void stubServices(Service... items) {
        listAnyNamespace(kubernetesClient.services(), new ServiceListBuilder().withItems(items).build());
    }

    /** ConfigMaps are listed with a server-side label filter: {@code inAnyNamespace().withLabel(k, v).list()}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void stubConfigMaps(ConfigMap... items) {
        FilterWatchListDeletable filtered = mock(FilterWatchListDeletable.class);
        lenient().when(filtered.list()).thenReturn(new ConfigMapListBuilder().withItems(items).build());
        AnyNamespaceOperation anyNamespace = mock(AnyNamespaceOperation.class);
        lenient().when(anyNamespace.withLabel("causa.io/datasource", "true")).thenReturn(filtered);
        lenient().when(kubernetesClient.configMaps().inAnyNamespace()).thenReturn(anyNamespace);
    }

    /**
     * Stubs {@code operation.inAnyNamespace().list()}. Mockito's deep stubs cannot resolve the generic
     * return type of {@code inAnyNamespace()}, so that step is mocked explicitly.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void listAnyNamespace(MixedOperation operation, KubernetesResourceList list) {
        AnyNamespaceOperation anyNamespace = mock(AnyNamespaceOperation.class);
        lenient().when(anyNamespace.list()).thenReturn(list);
        lenient().when(operation.inAnyNamespace()).thenReturn(anyNamespace);
    }

    /** Stubs {@code operation.inAnyNamespace().list()} to fail. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void failListAnyNamespace(MixedOperation operation, RuntimeException failure) {
        AnyNamespaceOperation anyNamespace = mock(AnyNamespaceOperation.class);
        lenient().when(anyNamespace.list()).thenThrow(failure);
        lenient().when(operation.inAnyNamespace()).thenReturn(anyNamespace);
    }

    // ---------------------------------------------------------------------------------------
    // Resource builders
    // ---------------------------------------------------------------------------------------

    private static GenericKubernetesResource customResource(String kind, String ns, String name) {
        return new GenericKubernetesResourceBuilder()
                .withApiVersion(OPERATOR_VERSION).withKind(kind)
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED)
                .addToLabels("team", "sre").endMetadata()
                .build();
    }

    private static Service svc(String ns, String name, String clusterIp, Integer port, Integer nodePort) {
        ServiceBuilder builder = new ServiceBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED)
                .addToLabels("app", name).endMetadata()
                .withNewSpec().withType("ClusterIP").withClusterIP(clusterIp).endSpec();
        if (port != null) {
            builder.editSpec().addNewPort().withPort(port).withNodePort(nodePort).endPort().endSpec();
        }
        return builder.build();
    }

    private static Service svc(String ns, String name) {
        return svc(ns, name, "10.0.0.1", 8080, null);
    }

    private static ConfigMap configMap(String ns, String name, Map<String, String> labels) {
        return new ConfigMapBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED)
                .withLabels(labels).endMetadata()
                .build();
    }

    // ---------------------------------------------------------------------------------------
    // Tests
    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("Prometheus Operator CRDs")
    class PrometheusOperatorCrds {

        @Test
        @DisplayName("Should parse a Prometheus resource into a PROMETHEUS datasource with the operated-service endpoint")
        void parsesPrometheus() {
            stubCustomResources("Prometheus", customResource("Prometheus", "monitoring", "k8s"));

            List<ClusterDatasource> result = service.discoverDatasources();

            assertThat(result).hasSize(1);
            ClusterDatasource ds = result.get(0);
            assertThat(ds.id()).isNull();
            assertThat(ds.namespace()).isEqualTo("monitoring");
            assertThat(ds.name()).isEqualTo("k8s");
            assertThat(ds.type()).isEqualTo(DatasourceType.PROMETHEUS);
            assertThat(ds.status()).isEqualTo("Active");
            assertThat(ds.provider()).isEqualTo(DatasourceProvider.PROMETHEUS_OPERATOR);
            assertThat(ds.labels()).containsEntry("team", "sre");
            assertThat(ds.k8sCreatedAt()).isEqualTo(OffsetDateTime.parse(CREATED));
            assertThat(ds.lastSeenAt()).isNull();
            assertThat(ds.endpoint()).isEqualTo(new ClusterDatasource.Endpoint(
                    "prometheus-operated", "monitoring", 9090, "http", null, null,
                    "http://prometheus-operated.monitoring.svc:9090"));
        }

        @Test
        @DisplayName("Should parse a PrometheusRule resource into a PROMETHEUS_RULE datasource without endpoint")
        void parsesPrometheusRule() {
            stubCustomResources("PrometheusRule", customResource("PrometheusRule", "monitoring", "node-alerts"));

            List<ClusterDatasource> result = service.discoverDatasources();

            assertThat(result).hasSize(1);
            assertThat(result.get(0).type()).isEqualTo(DatasourceType.PROMETHEUS_RULE);
            assertThat(result.get(0).provider()).isEqualTo(DatasourceProvider.PROMETHEUS_RULES);
            assertThat(result.get(0).endpoint()).isNull();
        }

        @Test
        @DisplayName("Should skip the CRDs without error when the Prometheus Operator API is not installed")
        void noCrdIsNotAnError() {
            lenient().when(kubernetesClient.hasApiGroup(OPERATOR_GROUP, false)).thenReturn(false);

            assertThat(service.discoverDatasources()).isEmpty();
            verify(kubernetesClient, never()).genericKubernetesResources(anyString(), anyString());
        }

        @Test
        @DisplayName("Should still discover Services when the Prometheus Operator API is not installed")
        void noCrdStillDiscoversServices() {
            lenient().when(kubernetesClient.hasApiGroup(OPERATOR_GROUP, false)).thenReturn(false);
            stubServices(svc("monitoring", "grafana"));

            assertThat(service.discoverDatasources()).extracting(ClusterDatasource::type)
                    .containsExactly(DatasourceType.GRAFANA);
        }

        @Test
        @DisplayName("Should propagate a failing CRD listing, not treat it as 'no CRDs'")
        void crdListingFailureThrows() {
            KubernetesClientException failure = new KubernetesClientException("forbidden", 403, null);
            failCustomResources("Prometheus", failure);

            assertThatThrownBy(() -> service.discoverDatasources())
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure);
        }

        @Test
        @DisplayName("Should propagate a failing API-group lookup, not treat it as 'not installed'")
        void apiGroupLookupFailureThrows() {
            KubernetesClientException failure = new KubernetesClientException("connection refused");
            lenient().when(kubernetesClient.hasApiGroup(OPERATOR_GROUP, false)).thenThrow(failure);

            assertThatThrownBy(() -> service.discoverDatasources())
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure);
        }
    }

    @Nested
    @DisplayName("Services")
    class Services {

        @ParameterizedTest(name = "{1}/{0} -> {2}")
        @CsvSource({
                "prometheus-k8s,                  monitoring,           PROMETHEUS",
                "prometheus,                      observability,        PROMETHEUS",
                "thanos-querier,                  monitoring,           PROMETHEUS",
                "prometheus-k8s,                  openshift-monitoring, OPENSHIFT_MONITORING",
                "thanos-querier,                  openshift-monitoring, OPENSHIFT_MONITORING",
                "alertmanager-main,               openshift-monitoring, ALERTMANAGER",
                "alertmanager-operated,           monitoring,           ALERTMANAGER",
                "grafana,                         monitoring,           GRAFANA",
                "kube-prometheus-grafana,         monitoring,           GRAFANA",
                "kubernetes-mcp-server,           causa,                CAUSA_MCP_SERVER",
                "prometheus-mcp-server,           causa,                CAUSA_MCP_SERVER",
                "kruize-mcp-server-service,       causa,                CAUSA_MCP_SERVER",
                "jafra-mcp-server,                causa,                JAFRA_ANALYZER",
        })
        @DisplayName("Should classify a Service by the tokens of its name")
        void classifiesByNameTokens(String name, String ns, DatasourceType expected) {
            assertThat(DatasourceDiscoveryService.classify(name, ns))
                    .map(DatasourceDiscoveryService.Classification::type)
                    .contains(expected);
        }

        @ParameterizedTest(name = "{1}/{0} is not a datasource")
        @CsvSource({
                "postgres,                causa",
                "causa-backend,           causa",
                "shop-db,                 causa-shop",
                "my-service,              default",
                "mcpserver,               default",
                "prometheusish,           default",
                "grafanalytics,           default",
                "cmcp-gateway,            default",
        })
        @DisplayName("Should ignore unrelated Services, including look-alike names and Causa-named namespaces")
        void ignoresUnrelatedServices(String name, String ns) {
            assertThat(DatasourceDiscoveryService.classify(name, ns)).isEmpty();
        }

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({
                "kubernetes-mcp-server, Kubernetes MCP Server",
                "prometheus-mcp-server, Prometheus MCP Server",
                "kruize-mcp-server,     Causa MCP Platform",
                "jafra-mcp,             Jafra Diagnostic MCP / Controller",
        })
        @DisplayName("Should label the provider of MCP servers")
        void labelsMcpProvider(String name, String provider) {
            assertThat(DatasourceDiscoveryService.classify(name, "causa"))
                    .map(DatasourceDiscoveryService.Classification::provider)
                    .contains(provider);
        }

        @Test
        @DisplayName("Should be case-insensitive")
        void isCaseInsensitive() {
            assertThat(DatasourceDiscoveryService.classify("Prometheus-K8s", "monitoring"))
                    .map(DatasourceDiscoveryService.Classification::type)
                    .contains(DatasourceType.PROMETHEUS);
        }

        @Test
        @DisplayName("Should build the internal URL and capture cluster IP, port and node port")
        void buildsEndpoint() {
            stubServices(svc("monitoring", "grafana", "10.96.0.12", 3000, 30300));

            ClusterDatasource ds = service.discoverDatasources().get(0);

            assertThat(ds.type()).isEqualTo(DatasourceType.GRAFANA);
            assertThat(ds.provider()).isEqualTo(DatasourceProvider.GRAFANA);
            assertThat(ds.status()).isEqualTo("Active");
            assertThat(ds.labels()).containsEntry("app", "grafana");
            assertThat(ds.endpoint()).isEqualTo(new ClusterDatasource.Endpoint(
                    "grafana", "monitoring", 3000, "http", "10.96.0.12", 30300,
                    "http://grafana.monitoring.svc:3000"));
        }

        @Test
        @DisplayName("Should use the first port and fall back to 8080 in the URL when the Service has no ports")
        void defaultsPortInUrl() {
            stubServices(svc("causa", "kubernetes-mcp-server", "10.96.0.7", null, null));

            ClusterDatasource ds = service.discoverDatasources().get(0);

            assertThat(ds.endpoint().port()).isNull();
            assertThat(ds.endpoint().clusterIp()).isEqualTo("10.96.0.7");
            assertThat(ds.endpoint().url()).isEqualTo("http://kubernetes-mcp-server.causa.svc:8080");
        }

        @Test
        @DisplayName("Should keep the cluster IP of a headless Service as 'None'")
        void keepsHeadlessClusterIp() {
            stubServices(svc("monitoring", "alertmanager-operated", "None", 9093, null));

            assertThat(service.discoverDatasources().get(0).endpoint().clusterIp()).isEqualTo("None");
        }

        @Test
        @DisplayName("Should list Causa MCP servers as CAUSA_MCP_SERVER datasources")
        void listsMcpServers() {
            stubServices(svc("causa", "kubernetes-mcp-server"), svc("causa", "postgres"));

            List<ClusterDatasource> result = service.discoverDatasources();

            assertThat(result).hasSize(1);
            assertThat(result.get(0).type()).isEqualTo(DatasourceType.CAUSA_MCP_SERVER);
            assertThat(result.get(0).name()).isEqualTo("kubernetes-mcp-server");
        }

        @Test
        @DisplayName("Should map a non-datasource Service to empty")
        void emptyForUnrelatedService() {
            assertThat(service.toClusterDatasource(svc("default", "my-service"))).isEmpty();
        }

        @Test
        @DisplayName("Should propagate a failing Service listing, not return an empty list")
        void serviceListingFailureThrows() {
            KubernetesClientException failure = new KubernetesClientException("connection refused");
            failListAnyNamespace(kubernetesClient.services(), failure);

            assertThatThrownBy(() -> service.discoverDatasources())
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure)
                    .extracting(e -> ((ClusterDiscoveryException) e).getErrorType())
                    .isEqualTo("KubernetesClientException");
        }
    }

    @Nested
    @DisplayName("ConfigMaps")
    class ConfigMaps {

        @Test
        @DisplayName("Should discover ConfigMaps labeled causa.io/datasource=true")
        void discoversLabeledConfigMap() {
            stubConfigMaps(configMap("apps", "loki-ds", Map.of("causa.io/datasource", "true")));

            List<ClusterDatasource> result = service.discoverDatasources();

            assertThat(result).hasSize(1);
            ClusterDatasource ds = result.get(0);
            assertThat(ds.namespace()).isEqualTo("apps");
            assertThat(ds.name()).isEqualTo("loki-ds");
            assertThat(ds.type()).isEqualTo(DatasourceType.CONFIGMAP_DATASOURCE);
            assertThat(ds.provider()).isEqualTo(DatasourceProvider.CONFIGMAP);
            assertThat(ds.endpoint()).isNull();
            assertThat(ds.labels()).containsEntry("causa.io/datasource", "true");
        }

        @Test
        @DisplayName("Should filter ConfigMaps by label on the server instead of listing them all")
        void filtersServerSide() {
            service.discoverDatasources();

            verify(kubernetesClient.configMaps().inAnyNamespace()).withLabel("causa.io/datasource", "true");
        }

        @Test
        @DisplayName("Should accept the label value case-insensitively")
        void labelValueIsCaseInsensitive() {
            assertThat(service.toClusterDatasource(configMap("a", "b", Map.of("causa.io/datasource", "True")))).isPresent();
        }

        @Test
        @DisplayName("Should ignore ConfigMaps without the label, with another value, or with other labels")
        void ignoresUnlabeledConfigMaps() {
            assertThat(service.toClusterDatasource(configMap("a", "none", null))).isEmpty();
            assertThat(service.toClusterDatasource(configMap("a", "false", Map.of("causa.io/datasource", "false")))).isEmpty();
            assertThat(service.toClusterDatasource(configMap("a", "grafana", Map.of("grafana_datasource", "1")))).isEmpty();
            assertThat(service.toClusterDatasource(configMap("a", "scrape", Map.of("prometheus.io/scrape", "true")))).isEmpty();
        }

        @Test
        @DisplayName("Should not expose ConfigMap data")
        void doesNotExposeData() {
            ConfigMap cm = new ConfigMapBuilder(configMap("a", "b", Map.of("causa.io/datasource", "true")))
                    .addToData("password", "s3cr3t").build();

            Optional<ClusterDatasource> ds = service.toClusterDatasource(cm);

            assertThat(ds).isPresent();
            assertThat(ds.get().toString()).doesNotContain("s3cr3t");
        }

        @Test
        @DisplayName("Should propagate a failing ConfigMap listing")
        @SuppressWarnings({"unchecked", "rawtypes"})
        void configMapListingFailureThrows() {
            KubernetesClientException failure = new KubernetesClientException("connection refused");
            FilterWatchListDeletable filtered = mock(FilterWatchListDeletable.class);
            lenient().when(filtered.list()).thenThrow(failure);
            AnyNamespaceOperation anyNamespace = mock(AnyNamespaceOperation.class);
            lenient().when(anyNamespace.withLabel("causa.io/datasource", "true")).thenReturn(filtered);
            lenient().when(kubernetesClient.configMaps().inAnyNamespace()).thenReturn(anyNamespace);

            assertThatThrownBy(() -> service.discoverDatasources())
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure);
        }
    }

    @Nested
    @DisplayName("discoverDatasources()")
    class DiscoverDatasources {

        @Test
        @DisplayName("Should return an empty list when the cluster genuinely has no datasources")
        void emptyClusterIsEmptyList() {
            assertThat(service.discoverDatasources()).isEmpty();
        }

        @Test
        @DisplayName("Should combine all sources, sorted by namespace, type and name")
        void combinesAndSorts() {
            stubCustomResources("Prometheus", customResource("Prometheus", "monitoring", "k8s"));
            stubServices(svc("monitoring", "grafana"), svc("causa", "kubernetes-mcp-server"));
            stubConfigMaps(configMap("apps", "loki-ds", Map.of("causa.io/datasource", "true")));

            assertThat(service.discoverDatasources())
                    .extracting(ClusterDatasource::namespace, ClusterDatasource::type, ClusterDatasource::name)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple("apps", DatasourceType.CONFIGMAP_DATASOURCE, "loki-ds"),
                            org.assertj.core.groups.Tuple.tuple("causa", DatasourceType.CAUSA_MCP_SERVER, "kubernetes-mcp-server"),
                            org.assertj.core.groups.Tuple.tuple("monitoring", DatasourceType.PROMETHEUS, "k8s"),
                            org.assertj.core.groups.Tuple.tuple("monitoring", DatasourceType.GRAFANA, "grafana"));
        }

        @Test
        @DisplayName("Should surface a failure to map a resource, not skip it")
        void mappingFailureThrows() {
            Service broken = new ServiceBuilder().build(); // no metadata
            stubServices(broken);

            assertThatThrownBy(() -> service.discoverDatasources())
                    .isInstanceOf(ClusterDiscoveryException.class);
        }
    }

    @Nested
    @DisplayName("toDto()")
    class ToDto {

        @Test
        @DisplayName("Should compute age from the creation time and map the endpoint")
        void mapsDto() {
            ClusterDatasource domain = new ClusterDatasource(null, "monitoring", "grafana", DatasourceType.GRAFANA,
                    "Active", DatasourceProvider.GRAFANA,
                    new ClusterDatasource.Endpoint("grafana", "monitoring", 3000, "http", "10.0.0.1", null,
                            "http://grafana.monitoring.svc:3000"),
                    Map.of("app", "grafana"), OffsetDateTime.parse(CREATED), null, null, null);

            DatasourceDto dto = service.toDto(domain, NOW);

            assertThat(dto.name()).isEqualTo("grafana");
            assertThat(dto.namespace()).isEqualTo("monitoring");
            assertThat(dto.type()).isEqualTo(DatasourceType.GRAFANA);
            assertThat(dto.status()).isEqualTo("Active");
            assertThat(dto.provider()).isEqualTo(DatasourceProvider.GRAFANA);
            assertThat(dto.labels()).containsEntry("app", "grafana");
            assertThat(dto.creationTimestamp()).isEqualTo(OffsetDateTime.parse(CREATED));
            assertThat(dto.age()).isEqualTo("3d4h");
            assertThat(dto.endpoint()).isEqualTo(new DatasourceDto.EndpointDto(
                    "grafana", "monitoring", 3000, "http", "10.0.0.1", null, "http://grafana.monitoring.svc:3000"));
        }

        @Test
        @DisplayName("Should map a datasource without endpoint or creation time")
        void nullEndpointAndTimestamp() {
            ClusterDatasource domain = new ClusterDatasource(null, "a", "rules", DatasourceType.PROMETHEUS_RULE,
                    "Active", null, null, null, null, null, null, null);

            DatasourceDto dto = service.toDto(domain, NOW);

            assertThat(dto.endpoint()).isNull();
            assertThat(dto.age()).isEqualTo("unknown");
        }
    }
}
