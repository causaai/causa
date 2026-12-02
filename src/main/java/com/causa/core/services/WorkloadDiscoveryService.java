package com.causa.core.services;

import com.causa.api.dto.response.WorkloadDto;
import com.causa.common.constants.InventoryConstants.WorkloadStatus;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.common.logging.CausaLogger;
import com.causa.common.logging.LogMessages;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterWorkload;
import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.api.model.LabelSelector;
import io.fabric8.kubernetes.api.model.LabelSelectorRequirement;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodTemplateSpec;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.apps.DaemonSet;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.StatefulSet;
import io.fabric8.kubernetes.api.model.batch.v1.CronJob;
import io.fabric8.kubernetes.api.model.batch.v1.Job;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.Listable;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.fabric8.openshift.api.model.DeploymentConfig;
import io.fabric8.openshift.client.OpenShiftClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Workload Discovery Service
 *
 * <p>Discovers Deployments, StatefulSets, DaemonSets, Jobs, CronJobs, standalone Pods and — on
 * OpenShift — DeploymentConfigs, and maps each one to a {@link ClusterWorkload}.
 *
 * <p><b>Pod correlation:</b> pods are listed once and grouped by namespace. A controller's pods are
 * the pods in its namespace whose labels match the controller's selector, which gives image
 * readiness, restart counts and pod names. Matching is by selector, never by pod-name prefix, so
 * {@code app} does not pick up the pods of {@code app-worker}. A container is {@code ready} only when
 * every correlated pod reports it ready, and its {@code restartCount} is summed across pods.
 *
 * <p><b>Failure handling:</b> any failure throws {@link ClusterDiscoveryException} instead of
 * returning a partial list — the reconcile step cannot tell "no workloads" from "listing failed", and
 * treating a failure as empty would purge the cache. The only tolerated absence is the OpenShift API:
 * DeploymentConfigs are skipped quietly on clusters that do not provide it.
 *
 * <p><b>Status:</b> each kind derives its status in one place using {@link WorkloadStatus}. Replica
 * based kinds are {@code Healthy} when {@code ready >= desired} (so a workload scaled to zero is
 * healthy), {@code Degraded} when none of the desired replicas are ready, and — for Deployments —
 * {@code Scaling} when only some are.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class WorkloadDiscoveryService {

    private static final CausaLogger log = CausaLogger.getLogger(WorkloadDiscoveryService.class);

    /** Kubernetes defaults {@code spec.replicas} to 1 when it is not set. */
    private static final int DEFAULT_REPLICAS = 1;

    private static final String OPENSHIFT_APPS_API_GROUP = WorkloadType.DEPLOYMENTCONFIG.getApiGroup();

    private static final String OPERATOR_IN = "In";
    private static final String OPERATOR_NOT_IN = "NotIn";
    private static final String OPERATOR_EXISTS = "Exists";
    private static final String OPERATOR_DOES_NOT_EXIST = "DoesNotExist";

    private static final Comparator<ClusterWorkload> BY_NAMESPACE_KIND_NAME =
            Comparator.comparing(ClusterWorkload::namespace)
                    .thenComparing(w -> w.kind().name())
                    .thenComparing(ClusterWorkload::name);

    private final KubernetesClient kubernetesClient;

    @Inject
    public WorkloadDiscoveryService(KubernetesClient kubernetesClient) {
        this.kubernetesClient = kubernetesClient;
    }

    /**
     * Discovers workloads, sorted by namespace, kind and name.
     *
     * @param namespace    restrict to one namespace; {@code null} or blank means all namespaces
     * @param workloadType restrict to one kind; {@code null} means all kinds
     * @return the discovered workloads; an empty list means the cluster really has none
     * @throws ClusterDiscoveryException if any listing or mapping failed
     */
    public List<ClusterWorkload> discoverWorkloads(String namespace, WorkloadType workloadType) {
        try {
            String namespaceFilter = namespace == null || namespace.isBlank() ? null : namespace;
            Map<String, List<Pod>> podsByNamespace = needsPods(workloadType)
                    ? listPods(namespaceFilter).stream()
                            .collect(Collectors.groupingBy(p -> p.getMetadata().getNamespace()))
                    : Map.of();

            List<ClusterWorkload> workloads = new ArrayList<>();
            if (includes(workloadType, WorkloadType.DEPLOYMENT)) {
                for (Deployment d : list(kubernetesClient.apps().deployments(), namespaceFilter)) {
                    workloads.add(toClusterWorkload(d, podsIn(podsByNamespace, d)));
                }
            }
            if (includes(workloadType, WorkloadType.STATEFULSET)) {
                for (StatefulSet s : list(kubernetesClient.apps().statefulSets(), namespaceFilter)) {
                    workloads.add(toClusterWorkload(s, podsIn(podsByNamespace, s)));
                }
            }
            if (includes(workloadType, WorkloadType.DAEMONSET)) {
                for (DaemonSet d : list(kubernetesClient.apps().daemonSets(), namespaceFilter)) {
                    workloads.add(toClusterWorkload(d, podsIn(podsByNamespace, d)));
                }
            }
            if (includes(workloadType, WorkloadType.JOB)) {
                for (Job j : list(kubernetesClient.batch().v1().jobs(), namespaceFilter)) {
                    workloads.add(toClusterWorkload(j));
                }
            }
            if (includes(workloadType, WorkloadType.CRONJOB)) {
                for (CronJob c : list(kubernetesClient.batch().v1().cronjobs(), namespaceFilter)) {
                    workloads.add(toClusterWorkload(c));
                }
            }
            if (includes(workloadType, WorkloadType.DEPLOYMENTCONFIG)) {
                workloads.addAll(discoverDeploymentConfigs(namespaceFilter, podsByNamespace));
            }
            if (includes(workloadType, WorkloadType.POD)) {
                podsByNamespace.values().stream()
                        .flatMap(List::stream)
                        .filter(WorkloadDiscoveryService::isStandalone)
                        .map(this::toClusterWorkload)
                        .forEach(workloads::add);
            }

            workloads.sort(BY_NAMESPACE_KIND_NAME);
            log.debug(LogMessages.Inventory.WORKLOADS_DISCOVERED)
                    .field("count", workloads.size())
                    .log();
            return List.copyOf(workloads);
        } catch (RuntimeException e) {
            log.error(LogMessages.Inventory.WORKLOAD_DISCOVERY_FAILED)
                    .field("errorType", e.getClass().getSimpleName())
                    .exception(e)
                    .log();
            throw new ClusterDiscoveryException(LogMessages.Inventory.WORKLOAD_DISCOVERY_FAILED, e);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Per-resource mapping — used by full discovery and by the watcher for individual events.
    // For the controller kinds, {@code namespacePods} are the pods in the resource's namespace;
    // the ones that belong to it are selected here.
    // ------------------------------------------------------------------------------------------

    public ClusterWorkload toClusterWorkload(Deployment deployment, List<Pod> namespacePods) {
        int desired = valueOrDefault(deployment.getSpec().getReplicas(), DEFAULT_REPLICAS);
        int ready = count(deployment.getStatus() == null ? null : deployment.getStatus().getReadyReplicas());
        int available = count(deployment.getStatus() == null ? null : deployment.getStatus().getAvailableReplicas());
        List<Pod> pods = select(deployment.getSpec().getSelector(), namespacePods);

        return build(deployment, WorkloadType.DEPLOYMENT, deploymentStatus(desired, ready),
                desired, ready, available, templateContainers(deployment.getSpec().getTemplate()), pods);
    }

    public ClusterWorkload toClusterWorkload(StatefulSet statefulSet, List<Pod> namespacePods) {
        int desired = valueOrDefault(statefulSet.getSpec().getReplicas(), DEFAULT_REPLICAS);
        int ready = count(statefulSet.getStatus() == null ? null : statefulSet.getStatus().getReadyReplicas());
        List<Pod> pods = select(statefulSet.getSpec().getSelector(), namespacePods);

        return build(statefulSet, WorkloadType.STATEFULSET, replicaStatus(desired, ready),
                desired, ready, ready, templateContainers(statefulSet.getSpec().getTemplate()), pods);
    }

    public ClusterWorkload toClusterWorkload(DaemonSet daemonSet, List<Pod> namespacePods) {
        var daemonStatus = daemonSet.getStatus();
        int desired = valueOrDefault(daemonStatus == null ? null : daemonStatus.getDesiredNumberScheduled(), DEFAULT_REPLICAS);
        int ready = count(daemonStatus == null ? null : daemonStatus.getNumberReady());
        List<Pod> pods = select(daemonSet.getSpec().getSelector(), namespacePods);

        return build(daemonSet, WorkloadType.DAEMONSET, replicaStatus(desired, ready),
                desired, ready, ready, templateContainers(daemonSet.getSpec().getTemplate()), pods);
    }

    public ClusterWorkload toClusterWorkload(DeploymentConfig deploymentConfig, List<Pod> namespacePods) {
        int desired = valueOrDefault(deploymentConfig.getSpec().getReplicas(), DEFAULT_REPLICAS);
        int ready = count(deploymentConfig.getStatus() == null ? null : deploymentConfig.getStatus().getReadyReplicas());
        List<Pod> pods = select(matchLabels(deploymentConfig.getSpec().getSelector()), namespacePods);

        return build(deploymentConfig, WorkloadType.DEPLOYMENTCONFIG, replicaStatus(desired, ready),
                desired, ready, ready, templateContainers(deploymentConfig.getSpec().getTemplate()), pods);
    }

    public ClusterWorkload toClusterWorkload(Job job) {
        int desired = valueOrDefault(job.getSpec() == null ? null : job.getSpec().getCompletions(), 1);
        int succeeded = count(job.getStatus() == null ? null : job.getStatus().getSucceeded());
        String status = succeeded >= desired ? WorkloadStatus.COMPLETED : WorkloadStatus.RUNNING;

        return build(job, WorkloadType.JOB, status, desired, succeeded, succeeded, List.of(), List.of());
    }

    public ClusterWorkload toClusterWorkload(CronJob cronJob) {
        boolean suspended = cronJob.getSpec() != null && Boolean.TRUE.equals(cronJob.getSpec().getSuspend());
        String status = suspended ? WorkloadStatus.SUSPENDED : WorkloadStatus.ACTIVE;

        return build(cronJob, WorkloadType.CRONJOB, status, 1, 1, 1, List.of(), List.of());
    }

    /** Maps a pod as a workload in its own right. Callers should only pass standalone pods. */
    public ClusterWorkload toClusterWorkload(Pod pod) {
        String phase = pod.getStatus() != null && pod.getStatus().getPhase() != null
                ? pod.getStatus().getPhase()
                : WorkloadStatus.UNKNOWN;
        int ready = WorkloadStatus.RUNNING.equalsIgnoreCase(phase) ? 1 : 0;
        List<io.fabric8.kubernetes.api.model.Container> specContainers =
                pod.getSpec() == null ? List.of() : nullToEmpty(pod.getSpec().getContainers());

        return build(pod, WorkloadType.POD, phase, 1, ready, ready, specContainers, List.of(pod));
    }

    /** @return {@code true} if the pod has no controller and is therefore tracked as its own workload */
    public static boolean isStandalone(Pod pod) {
        return pod.getMetadata().getOwnerReferences() == null || pod.getMetadata().getOwnerReferences().isEmpty();
    }

    /**
     * Builds the response DTO for a workload. The age is computed from the current time, so it is
     * correct for both live and cached workloads.
     */
    public WorkloadDto toDto(ClusterWorkload workload) {
        return toDto(workload, Instant.now());
    }

    WorkloadDto toDto(ClusterWorkload workload, Instant now) {
        List<WorkloadDto.ContainerDto> containers = workload.containers().stream()
                .map(c -> new WorkloadDto.ContainerDto(
                        c.name(), c.image(), c.ready(), c.restartCount(), c.resourcesRequests(), c.resourcesLimits()))
                .toList();

        return new WorkloadDto(
                workload.name(),
                workload.namespace(),
                workload.kind(),
                workload.apiGroup(),
                workload.status(),
                workload.desiredReplicas(),
                workload.readyReplicas(),
                workload.availableReplicas(),
                workload.k8sCreatedAt(),
                NamespaceDiscoveryService.calculateAge(workload.k8sCreatedAt(), now),
                workload.labels(),
                containers,
                workload.podNames());
    }

    // ------------------------------------------------------------------------------------------
    // Status derivation — the only place statuses are decided.
    // ------------------------------------------------------------------------------------------

    private static String deploymentStatus(int desired, int ready) {
        if (ready >= desired) {
            return WorkloadStatus.HEALTHY;
        }
        return ready == 0 ? WorkloadStatus.DEGRADED : WorkloadStatus.SCALING;
    }

    private static String replicaStatus(int desired, int ready) {
        return ready >= desired ? WorkloadStatus.HEALTHY : WorkloadStatus.DEGRADED;
    }

    // ------------------------------------------------------------------------------------------
    // Listing
    // ------------------------------------------------------------------------------------------

    private List<ClusterWorkload> discoverDeploymentConfigs(String namespace, Map<String, List<Pod>> podsByNamespace) {
        // DeploymentConfigs only exist on OpenShift. Their absence is the one non-error "missing" case;
        // a failing API-group lookup still throws, so an outage is never mistaken for "not OpenShift".
        if (!kubernetesClient.hasApiGroup(OPENSHIFT_APPS_API_GROUP, false)) {
            log.debug(LogMessages.Inventory.OPENSHIFT_API_UNAVAILABLE).log();
            return List.of();
        }
        OpenShiftClient openShiftClient = kubernetesClient.adapt(OpenShiftClient.class);
        List<ClusterWorkload> result = new ArrayList<>();
        for (DeploymentConfig dc : list(openShiftClient.deploymentConfigs(), namespace)) {
            result.add(toClusterWorkload(dc, podsIn(podsByNamespace, dc)));
        }
        return result;
    }

    /**
     * Lists pods for correlation. Used by full discovery and by the watcher, which needs a
     * namespace's pods to map a single Deployment or StatefulSet event.
     *
     * @param namespace {@code null} means all namespaces
     */
    public List<Pod> listPods(String namespace) {
        return list(kubernetesClient.pods(), namespace);
    }

    private static <T extends HasMetadata, L extends KubernetesResourceList<T>, R extends Resource<T>>
            List<T> list(MixedOperation<T, L, R> operation, String namespace) {
        Listable<L> listable = namespace == null ? operation.inAnyNamespace() : operation.inNamespace(namespace);
        return listable.list().getItems();
    }

    /** Pods are only needed for kinds that correlate them or for standalone pods themselves. */
    private static boolean needsPods(WorkloadType filter) {
        return filter != WorkloadType.JOB && filter != WorkloadType.CRONJOB;
    }

    private static boolean includes(WorkloadType filter, WorkloadType type) {
        return filter == null || filter == type;
    }

    private static List<Pod> podsIn(Map<String, List<Pod>> podsByNamespace, HasMetadata resource) {
        return podsByNamespace.getOrDefault(resource.getMetadata().getNamespace(), List.of());
    }

    // ------------------------------------------------------------------------------------------
    // Pod correlation and container mapping
    // ------------------------------------------------------------------------------------------

    private ClusterWorkload build(HasMetadata resource, WorkloadType kind, String status,
                                  int desired, int ready, int available,
                                  List<io.fabric8.kubernetes.api.model.Container> specContainers,
                                  List<Pod> pods) {
        String name = resource.getMetadata().getName();
        List<String> podNames = pods.stream().map(p -> p.getMetadata().getName()).sorted().toList();

        return new ClusterWorkload(
                null,
                resource.getMetadata().getNamespace(),
                name,
                kind,
                null,
                status,
                desired,
                ready,
                available,
                NamespaceDiscoveryService.parseCreationTimestamp(resource.getMetadata().getCreationTimestamp(), name),
                resource.getMetadata().getLabels(),
                toContainers(specContainers, pods),
                podNames,
                null,
                null,
                null);
    }

    private static List<ClusterWorkload.Container> toContainers(
            List<io.fabric8.kubernetes.api.model.Container> specContainers, List<Pod> pods) {
        Map<String, List<ContainerStatus>> statusesByName = new HashMap<>();
        for (Pod pod : pods) {
            if (pod.getStatus() != null && pod.getStatus().getContainerStatuses() != null) {
                for (ContainerStatus cs : pod.getStatus().getContainerStatuses()) {
                    statusesByName.computeIfAbsent(cs.getName(), k -> new ArrayList<>()).add(cs);
                }
            }
        }

        return specContainers.stream().map(c -> {
            List<ContainerStatus> statuses = statusesByName.getOrDefault(c.getName(), List.of());
            boolean ready = !statuses.isEmpty() && statuses.stream().allMatch(cs -> Boolean.TRUE.equals(cs.getReady()));
            int restarts = statuses.stream().mapToInt(cs -> count(cs.getRestartCount())).sum();
            return new ClusterWorkload.Container(
                    c.getName(),
                    c.getImage(),
                    ready,
                    restarts,
                    quantities(c.getResources() == null ? null : c.getResources().getRequests()),
                    quantities(c.getResources() == null ? null : c.getResources().getLimits()));
        }).toList();
    }

    /** Quantities are rendered with their unit ({@code 500m}, {@code 128Mi}), not just the number. */
    private static Map<String, String> quantities(Map<String, Quantity> quantities) {
        if (quantities == null) {
            return Map.of();
        }
        return quantities.entrySet().stream()
                .filter(e -> e.getValue() != null)
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().toString()));
    }

    private static List<io.fabric8.kubernetes.api.model.Container> templateContainers(PodTemplateSpec template) {
        return template == null || template.getSpec() == null ? List.of() : nullToEmpty(template.getSpec().getContainers());
    }

    private static List<Pod> select(LabelSelector selector, List<Pod> pods) {
        if (selector == null) {
            return List.of();
        }
        return pods.stream().filter(p -> matches(selector, p)).toList();
    }

    private static LabelSelector matchLabels(Map<String, String> labels) {
        if (labels == null || labels.isEmpty()) {
            return null;
        }
        LabelSelector selector = new LabelSelector();
        selector.setMatchLabels(labels);
        return selector;
    }

    /**
     * Evaluates a Kubernetes label selector. An empty selector matches nothing: a controller without
     * a selector must not claim every pod in the namespace.
     */
    static boolean matches(LabelSelector selector, Pod pod) {
        Map<String, String> matchLabels = selector.getMatchLabels() == null ? Map.of() : selector.getMatchLabels();
        List<LabelSelectorRequirement> expressions =
                selector.getMatchExpressions() == null ? List.of() : selector.getMatchExpressions();
        if (matchLabels.isEmpty() && expressions.isEmpty()) {
            return false;
        }

        Map<String, String> labels = pod.getMetadata().getLabels() == null ? Map.of() : pod.getMetadata().getLabels();
        for (Map.Entry<String, String> e : matchLabels.entrySet()) {
            if (!Objects.equals(labels.get(e.getKey()), e.getValue())) {
                return false;
            }
        }
        return expressions.stream().allMatch(r -> satisfies(r, labels));
    }

    private static boolean satisfies(LabelSelectorRequirement requirement, Map<String, String> labels) {
        String value = labels.get(requirement.getKey());
        List<String> values = requirement.getValues() == null ? List.of() : requirement.getValues();
        return switch (requirement.getOperator()) {
            case OPERATOR_IN -> value != null && values.contains(value);
            case OPERATOR_NOT_IN -> value == null || !values.contains(value);
            case OPERATOR_EXISTS -> labels.containsKey(requirement.getKey());
            case OPERATOR_DOES_NOT_EXIST -> !labels.containsKey(requirement.getKey());
            default -> false;
        };
    }

    private static int valueOrDefault(Integer value, int defaultValue) {
        return value != null ? value : defaultValue;
    }

    /** Status counters are optional in the API; absent means zero. */
    private static int count(Integer value) {
        return valueOrDefault(value, 0);
    }

    private static <T> List<T> nullToEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
