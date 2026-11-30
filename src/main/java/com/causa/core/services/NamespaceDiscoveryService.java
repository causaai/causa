package com.causa.core.services;

import com.causa.api.dto.response.NamespaceDto;
import com.causa.common.constants.InventoryConstants.Display;
import com.causa.common.constants.InventoryConstants.NamespaceCategory;
import com.causa.common.constants.InventoryConstants.NamespacePhase;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.common.logging.CausaLogger;
import com.causa.common.logging.LogMessages;
import com.causa.core.domain.ClusterNamespace;
import io.fabric8.kubernetes.api.model.Namespace;
import io.fabric8.kubernetes.client.KubernetesClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Namespace Discovery Service
 *
 * <p>Lists cluster namespaces through the Kubernetes client and maps each one to a
 * {@link ClusterNamespace} with a category.
 *
 * <p><b>Failure handling:</b> a failed listing throws {@link ClusterDiscoveryException} instead of
 * returning an empty list. The reconcile step cannot tell "the cluster has no namespaces" from "the
 * listing failed", and treating a failure as empty would purge the whole cache.
 *
 * <p><b>Classification:</b> categories are assigned from exact names and prefixes only — never by
 * substring — so a user namespace such as {@code causa-shop} or {@code my-monitoring-app} stays an
 * {@link NamespaceCategory#APPLICATION Application}. All rules live in {@link #categorize(String)}.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class NamespaceDiscoveryService {

    private static final CausaLogger log = CausaLogger.getLogger(NamespaceDiscoveryService.class);

    // Classification rules — evaluated in the order listed in categorize().
    private static final Set<String> SYSTEM_NAMES =
            Set.of("default", "local-path-storage");
    private static final String SYSTEM_PREFIX = "kube-";

    private static final Set<String> OBSERVABILITY_NAMES =
            Set.of("monitoring", "observability", "prometheus", "grafana",
                    "openshift-monitoring", "openshift-user-workload-monitoring");

    private static final Set<String> CAUSA_CONTROL_PLANE_NAMES =
            Set.of("causa", "jafra", "openshift-tuning", "olm", "operators", "cert-manager");

    private static final String OPENSHIFT_SYSTEM_NAME = "openshift";
    private static final String OPENSHIFT_SYSTEM_PREFIX = "openshift-";

    private static final Comparator<ClusterNamespace> BY_NAME = Comparator.comparing(ClusterNamespace::name);

    private final KubernetesClient kubernetesClient;

    @Inject
    public NamespaceDiscoveryService(KubernetesClient kubernetesClient) {
        this.kubernetesClient = kubernetesClient;
    }

    /**
     * Lists all namespaces in the cluster, sorted by name.
     *
     * @return the discovered namespaces; an empty list means the cluster really has none
     * @throws ClusterDiscoveryException if the namespaces could not be listed
     */
    public List<ClusterNamespace> discoverNamespaces() {
        try {
            List<ClusterNamespace> namespaces = kubernetesClient.namespaces().list().getItems().stream()
                    .map(this::toClusterNamespace)
                    .sorted(BY_NAME)
                    .toList();
            log.debug(LogMessages.Inventory.NAMESPACES_DISCOVERED)
                    .field("count", namespaces.size())
                    .log();
            return namespaces;
        } catch (RuntimeException e) {
            log.error(LogMessages.Inventory.NAMESPACE_DISCOVERY_FAILED)
                    .field("errorType", e.getClass().getSimpleName())
                    .exception(e)
                    .log();
            throw new ClusterDiscoveryException(LogMessages.Inventory.NAMESPACE_DISCOVERY_FAILED, e);
        }
    }

    /**
     * Maps a single Kubernetes namespace to the domain model. Used by full discovery and by the
     * watcher for individual events.
     *
     * @param namespace the Kubernetes namespace
     * @return the domain model, without persistence fields ({@code id}, {@code lastSeenAt}, ...)
     */
    public ClusterNamespace toClusterNamespace(Namespace namespace) {
        String name = namespace.getMetadata().getName();
        String phase = namespace.getStatus() != null && namespace.getStatus().getPhase() != null
                ? namespace.getStatus().getPhase()
                : NamespacePhase.ACTIVE;

        return new ClusterNamespace(
                null,
                name,
                phase,
                categorize(name),
                parseCreationTimestamp(namespace.getMetadata().getCreationTimestamp(), name),
                namespace.getMetadata().getLabels(),
                null,
                null,
                null);
    }

    /**
     * Builds the response DTO for a namespace. The age is computed from the current time, so it is
     * correct for both live and cached namespaces.
     *
     * @param namespace       the namespace
     * @param workloadCount   number of workloads in the namespace
     * @param datasourceCount number of datasources in the namespace
     */
    public NamespaceDto toDto(ClusterNamespace namespace, int workloadCount, int datasourceCount) {
        return toDto(namespace, workloadCount, datasourceCount, Instant.now());
    }

    NamespaceDto toDto(ClusterNamespace namespace, int workloadCount, int datasourceCount, Instant now) {
        return new NamespaceDto(
                namespace.name(),
                namespace.status(),
                namespace.category(),
                namespace.k8sCreatedAt(),
                calculateAge(namespace.k8sCreatedAt(), now),
                namespace.labels(),
                workloadCount,
                datasourceCount);
    }

    /**
     * Assigns a category from the namespace name. Rules are exact names and prefixes, checked in
     * this order: System, Observability, Causa Control Plane, OpenShift System, otherwise
     * Application.
     *
     * @param name the namespace name
     * @return one of the {@link NamespaceCategory} values
     */
    public static String categorize(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.startsWith(SYSTEM_PREFIX) || SYSTEM_NAMES.contains(lower)) {
            return NamespaceCategory.SYSTEM;
        }
        if (OBSERVABILITY_NAMES.contains(lower)) {
            return NamespaceCategory.OBSERVABILITY;
        }
        if (CAUSA_CONTROL_PLANE_NAMES.contains(lower)) {
            return NamespaceCategory.CAUSA_CONTROL_PLANE;
        }
        if (lower.equals(OPENSHIFT_SYSTEM_NAME) || lower.startsWith(OPENSHIFT_SYSTEM_PREFIX)) {
            return NamespaceCategory.OPENSHIFT_SYSTEM;
        }
        return NamespaceCategory.APPLICATION;
    }

    /**
     * Formats the time elapsed since {@code created} as {@code 3d4h}, {@code 5h12m} or {@code 7m}.
     *
     * @param created creation time, may be {@code null}
     * @param now     the reference time
     * @return the formatted age, or {@code "unknown"} when {@code created} is {@code null}
     */
    public static String calculateAge(OffsetDateTime created, Instant now) {
        if (created == null) {
            return Display.UNKNOWN_AGE;
        }
        Duration age = Duration.between(created.toInstant(), now);
        if (age.isNegative()) {
            age = Duration.ZERO;
        }
        if (age.toDays() > 0) {
            return age.toDays() + "d" + age.toHoursPart() + "h";
        }
        if (age.toHours() > 0) {
            return age.toHours() + "h" + age.toMinutesPart() + "m";
        }
        return age.toMinutes() + "m";
    }

    /**
     * Parses a Kubernetes {@code creationTimestamp}. Shared with the other discovery services.
     *
     * @return the parsed time, or {@code null} when it is missing or unparseable
     */
    static OffsetDateTime parseCreationTimestamp(String timestamp, String resourceName) {
        if (timestamp == null || timestamp.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(timestamp);
        } catch (DateTimeParseException e) {
            log.warn(LogMessages.Inventory.INVALID_CREATION_TIMESTAMP)
                    .field("resource", resourceName)
                    .field("creationTimestamp", timestamp)
                    .log();
            return null;
        }
    }
}
