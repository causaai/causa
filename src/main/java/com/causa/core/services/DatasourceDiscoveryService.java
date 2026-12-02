package com.causa.core.services;

import com.causa.api.dto.response.DatasourceDto;
import com.causa.common.constants.InventoryConstants.DatasourceLabel;
import com.causa.common.constants.InventoryConstants.DatasourceProvider;
import com.causa.common.constants.InventoryConstants.DatasourceStatus;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.common.logging.CausaLogger;
import com.causa.common.logging.LogMessages;
import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServicePort;
import io.fabric8.kubernetes.client.KubernetesClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Datasource Discovery Service
 *
 * <p>Discovers the telemetry and observability datasources of a cluster and maps each one to a
 * {@link ClusterDatasource}:
 * <ul>
 *   <li>Prometheus Operator CRDs — {@code Prometheus} and {@code PrometheusRule};</li>
 *   <li>in-cluster Services — Prometheus, Alertmanager, Thanos, Grafana and OpenShift monitoring;</li>
 *   <li>Causa MCP servers (type {@code CAUSA_MCP_SERVER}) exposed as Services;</li>
 *   <li>ConfigMaps labeled {@code causa.io/datasource=true}.</li>
 * </ul>
 *
 * <p><b>Failure handling:</b> any failure throws {@link ClusterDiscoveryException} instead of
 * returning a partial list — the reconcile step cannot tell "no datasources" from "listing failed",
 * and treating a failure as empty would purge the cache. The only tolerated absence is the
 * Prometheus Operator API: its CRDs are skipped quietly on clusters that do not provide it.
 *
 * <p><b>Classification:</b> Services are classified by the dash-separated tokens of their name
 * ({@code prometheus-k8s}, {@code kubernetes-mcp-server}), never by substring and never by the
 * namespace they live in, so a service such as {@code shop-db} in a {@code causa-shop} namespace is
 * not mistaken for a Causa component. All rules live in {@link #classify(String, String)}.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class DatasourceDiscoveryService {

    private static final CausaLogger log = CausaLogger.getLogger(DatasourceDiscoveryService.class);

    // Package-private: the watcher opens watches on the same custom resources.
    static final String PROMETHEUS_OPERATOR_API_GROUP = "monitoring.coreos.com";
    static final String PROMETHEUS_OPERATOR_API_VERSION = PROMETHEUS_OPERATOR_API_GROUP + "/v1";
    static final String PROMETHEUS_KIND = "Prometheus";
    static final String PROMETHEUS_RULE_KIND = "PrometheusRule";

    /**
     * The Prometheus Operator creates this headless Service in the namespace of every Prometheus
     * resource; it is the stable address to reach those instances.
     */
    private static final String PROMETHEUS_OPERATED_SERVICE = "prometheus-operated";
    private static final int PROMETHEUS_PORT = 9090;
    private static final int DEFAULT_SERVICE_PORT = 8080;
    private static final String HTTP = "http";

    private static final String OPENSHIFT_MONITORING_NAMESPACE = "openshift-monitoring";

    private static final String TOKEN_MCP = "mcp";
    private static final String TOKEN_JAFRA = "jafra";
    private static final String TOKEN_KUBERNETES = "kubernetes";
    private static final String TOKEN_PROMETHEUS = "prometheus";
    private static final String TOKEN_THANOS = "thanos";
    private static final String TOKEN_ALERTMANAGER = "alertmanager";
    private static final String TOKEN_GRAFANA = "grafana";

    private static final Comparator<ClusterDatasource> BY_NAMESPACE_TYPE_NAME =
            Comparator.comparing(ClusterDatasource::namespace)
                    .thenComparing(ClusterDatasource::type)
                    .thenComparing(ClusterDatasource::name);

    private final KubernetesClient kubernetesClient;

    @Inject
    public DatasourceDiscoveryService(KubernetesClient kubernetesClient) {
        this.kubernetesClient = kubernetesClient;
    }

    /**
     * Discovers datasources, sorted by namespace, type and name.
     *
     * @return the discovered datasources; an empty list means the cluster really has none
     * @throws ClusterDiscoveryException if any listing or mapping failed
     */
    public List<ClusterDatasource> discoverDatasources() {
        try {
            List<ClusterDatasource> datasources = new ArrayList<>();
            datasources.addAll(discoverPrometheusOperatorResources());
            datasources.addAll(discoverServices());
            datasources.addAll(discoverConfigMaps());

            datasources.sort(BY_NAMESPACE_TYPE_NAME);
            log.debug(LogMessages.Inventory.DATASOURCES_DISCOVERED)
                    .field("count", datasources.size())
                    .log();
            return List.copyOf(datasources);
        } catch (RuntimeException e) {
            log.error(LogMessages.Inventory.DATASOURCE_DISCOVERY_FAILED)
                    .field("errorType", e.getClass().getSimpleName())
                    .exception(e)
                    .log();
            throw new ClusterDiscoveryException(LogMessages.Inventory.DATASOURCE_DISCOVERY_FAILED, e);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Per-resource mapping — used by full discovery and by the watcher for individual events.
    // ------------------------------------------------------------------------------------------

    /**
     * Maps a Prometheus Operator {@code Prometheus} resource.
     *
     * <p>Its endpoint is the operator-managed {@code prometheus-operated} Service of the same
     * namespace, which is headless and therefore has no cluster IP.
     */
    public ClusterDatasource toPrometheusDatasource(GenericKubernetesResource prometheus) {
        String namespace = prometheus.getMetadata().getNamespace();
        ClusterDatasource.Endpoint endpoint = new ClusterDatasource.Endpoint(
                PROMETHEUS_OPERATED_SERVICE, namespace, PROMETHEUS_PORT, HTTP, null, null,
                internalUrl(PROMETHEUS_OPERATED_SERVICE, namespace, PROMETHEUS_PORT));

        return build(prometheus, DatasourceType.PROMETHEUS, DatasourceProvider.PROMETHEUS_OPERATOR, endpoint);
    }

    /** Maps a Prometheus Operator {@code PrometheusRule} resource. Rules have no endpoint. */
    public ClusterDatasource toPrometheusRuleDatasource(GenericKubernetesResource prometheusRule) {
        return build(prometheusRule, DatasourceType.PROMETHEUS_RULE, DatasourceProvider.PROMETHEUS_RULES, null);
    }

    /**
     * Maps a Service to a datasource.
     *
     * @return the datasource, or empty if the Service is neither a monitoring component nor a
     *         Causa MCP server. A watcher uses this to ignore unrelated Services.
     */
    public Optional<ClusterDatasource> toClusterDatasource(Service service) {
        String name = service.getMetadata().getName();
        String namespace = service.getMetadata().getNamespace();

        return classify(name, namespace).map(c -> {
            List<ServicePort> ports = service.getSpec().getPorts();
            ServicePort port = ports == null || ports.isEmpty() ? null : ports.get(0);
            Integer servicePort = port == null ? null : port.getPort();
            ClusterDatasource.Endpoint endpoint = new ClusterDatasource.Endpoint(
                    name, namespace, servicePort, HTTP,
                    service.getSpec().getClusterIP(),
                    port == null ? null : port.getNodePort(),
                    internalUrl(name, namespace, servicePort == null ? DEFAULT_SERVICE_PORT : servicePort));
            return build(service, c.type(), c.provider(), endpoint);
        });
    }

    /**
     * Maps a ConfigMap to a datasource.
     *
     * @return the datasource, or empty if the ConfigMap is not labeled {@code causa.io/datasource=true}
     */
    public Optional<ClusterDatasource> toClusterDatasource(ConfigMap configMap) {
        if (!isDatasourceConfigMap(configMap)) {
            return Optional.empty();
        }
        return Optional.of(build(configMap, DatasourceType.CONFIGMAP_DATASOURCE, DatasourceProvider.CONFIGMAP, null));
    }

    /** @return {@code true} if the ConfigMap is labeled {@code causa.io/datasource=true} */
    public static boolean isDatasourceConfigMap(ConfigMap configMap) {
        return configMap.getMetadata().getLabels() != null
                && DatasourceLabel.VALUE.equalsIgnoreCase(configMap.getMetadata().getLabels().get(DatasourceLabel.KEY));
    }

    /**
     * Builds the response DTO for a datasource. The age is computed from the current time, so it is
     * correct for both live and cached datasources.
     */
    public DatasourceDto toDto(ClusterDatasource datasource) {
        return toDto(datasource, Instant.now());
    }

    DatasourceDto toDto(ClusterDatasource datasource, Instant now) {
        ClusterDatasource.Endpoint e = datasource.endpoint();
        DatasourceDto.EndpointDto endpoint = e == null ? null : new DatasourceDto.EndpointDto(
                e.serviceName(), e.namespace(), e.port(), e.protocol(), e.clusterIp(), e.nodePort(), e.url());

        return new DatasourceDto(
                datasource.name(),
                datasource.namespace(),
                datasource.type(),
                datasource.status(),
                datasource.provider(),
                endpoint,
                datasource.labels(),
                datasource.k8sCreatedAt(),
                NamespaceDiscoveryService.calculateAge(datasource.k8sCreatedAt(), now));
    }

    // ------------------------------------------------------------------------------------------
    // Classification — the only place a Service is recognised as a datasource.
    // ------------------------------------------------------------------------------------------

    record Classification(DatasourceType type, String provider) {}

    /**
     * Recognises a Service by the dash-separated tokens of its name. Rules are checked in this
     * order: Causa MCP servers, Alertmanager, Grafana, then Prometheus / Thanos — which is
     * OpenShift monitoring when it lives in {@code openshift-monitoring}.
     *
     * @return the datasource type and provider, or empty for an unrelated Service
     */
    static Optional<Classification> classify(String serviceName, String namespace) {
        Set<String> tokens = Set.of(serviceName.toLowerCase(Locale.ROOT).split("-"));

        if (tokens.contains(TOKEN_MCP)) {
            if (tokens.contains(TOKEN_JAFRA)) {
                return Optional.of(new Classification(DatasourceType.JAFRA_ANALYZER, DatasourceProvider.JAFRA_ANALYZER));
            }
            String provider = DatasourceProvider.CAUSA_MCP_PLATFORM;
            if (tokens.contains(TOKEN_KUBERNETES)) {
                provider = DatasourceProvider.KUBERNETES_MCP;
            } else if (tokens.contains(TOKEN_PROMETHEUS)) {
                provider = DatasourceProvider.PROMETHEUS_MCP;
            }
            return Optional.of(new Classification(DatasourceType.CAUSA_MCP_SERVER, provider));
        }
        if (tokens.contains(TOKEN_ALERTMANAGER)) {
            return Optional.of(new Classification(DatasourceType.ALERTMANAGER, DatasourceProvider.ALERTMANAGER));
        }
        if (tokens.contains(TOKEN_GRAFANA)) {
            return Optional.of(new Classification(DatasourceType.GRAFANA, DatasourceProvider.GRAFANA));
        }
        if (tokens.contains(TOKEN_PROMETHEUS) || tokens.contains(TOKEN_THANOS)) {
            return OPENSHIFT_MONITORING_NAMESPACE.equalsIgnoreCase(namespace)
                    ? Optional.of(new Classification(DatasourceType.OPENSHIFT_MONITORING, DatasourceProvider.OPENSHIFT_MONITORING))
                    : Optional.of(new Classification(DatasourceType.PROMETHEUS, DatasourceProvider.IN_CLUSTER_MONITORING));
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------------------------------
    // Listing
    // ------------------------------------------------------------------------------------------

    private List<ClusterDatasource> discoverPrometheusOperatorResources() {
        // The Prometheus Operator CRDs are optional. Their absence is the one non-error "missing"
        // case; a failing API-group lookup still throws, so an outage is never mistaken for "not installed".
        if (!kubernetesClient.hasApiGroup(PROMETHEUS_OPERATOR_API_GROUP, false)) {
            log.debug(LogMessages.Inventory.CRD_QUERY_SKIPPED).log();
            return List.of();
        }

        List<ClusterDatasource> result = new ArrayList<>();
        for (GenericKubernetesResource p : listCustomResources(PROMETHEUS_KIND)) {
            result.add(toPrometheusDatasource(p));
        }
        for (GenericKubernetesResource r : listCustomResources(PROMETHEUS_RULE_KIND)) {
            result.add(toPrometheusRuleDatasource(r));
        }
        return result;
    }

    private List<GenericKubernetesResource> listCustomResources(String kind) {
        return kubernetesClient.genericKubernetesResources(PROMETHEUS_OPERATOR_API_VERSION, kind)
                .inAnyNamespace().list().getItems();
    }

    private List<ClusterDatasource> discoverServices() {
        return kubernetesClient.services().inAnyNamespace().list().getItems().stream()
                .map(this::toClusterDatasource)
                .flatMap(Optional::stream)
                .toList();
    }

    private List<ClusterDatasource> discoverConfigMaps() {
        // Filtered server-side: listing every ConfigMap (with its data) in the cluster is wasteful.
        return kubernetesClient.configMaps().inAnyNamespace()
                .withLabel(DatasourceLabel.KEY, DatasourceLabel.VALUE)
                .list().getItems().stream()
                .map(this::toClusterDatasource)
                .flatMap(Optional::stream)
                .toList();
    }

    // ------------------------------------------------------------------------------------------
    // Mapping helpers
    // ------------------------------------------------------------------------------------------

    private static ClusterDatasource build(HasMetadata resource, DatasourceType type, String provider,
                                           ClusterDatasource.Endpoint endpoint) {
        String name = resource.getMetadata().getName();
        return new ClusterDatasource(
                null,
                resource.getMetadata().getNamespace(),
                name,
                type,
                DatasourceStatus.ACTIVE,
                provider,
                endpoint,
                resource.getMetadata().getLabels(),
                NamespaceDiscoveryService.parseCreationTimestamp(resource.getMetadata().getCreationTimestamp(), name),
                null,
                null,
                null);
    }

    private static String internalUrl(String serviceName, String namespace, int port) {
        return HTTP + "://" + serviceName + "." + namespace + ".svc:" + port;
    }
}
