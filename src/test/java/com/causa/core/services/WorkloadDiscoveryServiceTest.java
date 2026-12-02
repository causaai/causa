package com.causa.core.services;

import com.causa.api.dto.response.WorkloadDto;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterWorkload;
import io.fabric8.kubernetes.api.model.ContainerBuilder;
import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.api.model.LabelSelector;
import io.fabric8.kubernetes.api.model.LabelSelectorBuilder;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodBuilder;
import io.fabric8.kubernetes.api.model.PodListBuilder;
import io.fabric8.kubernetes.api.model.PodTemplateSpec;
import io.fabric8.kubernetes.api.model.PodTemplateSpecBuilder;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.apps.DaemonSet;
import io.fabric8.kubernetes.api.model.apps.DaemonSetBuilder;
import io.fabric8.kubernetes.api.model.apps.DaemonSetListBuilder;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.api.model.apps.DeploymentListBuilder;
import io.fabric8.kubernetes.api.model.apps.StatefulSet;
import io.fabric8.kubernetes.api.model.apps.StatefulSetBuilder;
import io.fabric8.kubernetes.api.model.apps.StatefulSetListBuilder;
import io.fabric8.kubernetes.api.model.batch.v1.CronJob;
import io.fabric8.kubernetes.api.model.batch.v1.CronJobBuilder;
import io.fabric8.kubernetes.api.model.batch.v1.CronJobListBuilder;
import io.fabric8.kubernetes.api.model.batch.v1.Job;
import io.fabric8.kubernetes.api.model.batch.v1.JobBuilder;
import io.fabric8.kubernetes.api.model.batch.v1.JobListBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.AnyNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.openshift.api.model.DeploymentConfig;
import io.fabric8.openshift.api.model.DeploymentConfigBuilder;
import io.fabric8.openshift.api.model.DeploymentConfigListBuilder;
import io.fabric8.openshift.client.OpenShiftClient;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link WorkloadDiscoveryService}.
 *
 * <p>The Kubernetes client is mocked with Mockito — no cluster or mock API server is needed.
 *
 * @since 0.0.8
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("WorkloadDiscoveryService Tests")
class WorkloadDiscoveryServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");
    private static final String CREATED = "2026-01-07T07:30:00Z";
    private static final String NS = "shop";

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private KubernetesClient kubernetesClient;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private OpenShiftClient openShiftClient;

    private WorkloadDiscoveryService service;

    @BeforeEach
    void setUp() {
        service = new WorkloadDiscoveryService(kubernetesClient);
        // Every kind lists empty by default; tests override the kinds they care about.
        stubPods();
        stubDeployments();
        stubStatefulSets();
        stubDaemonSets();
        stubJobs();
        stubCronJobs();
        lenient().when(kubernetesClient.hasApiGroup("apps.openshift.io", false)).thenReturn(false);
    }

    // ---------------------------------------------------------------------------------------
    // Stubbing helpers
    // ---------------------------------------------------------------------------------------

    private void stubPods(Pod... pods) {
        listAnyNamespace(kubernetesClient.pods(), new PodListBuilder().withItems(pods).build());
    }

    private void stubDeployments(Deployment... items) {
        listAnyNamespace(kubernetesClient.apps().deployments(), new DeploymentListBuilder().withItems(items).build());
    }

    private void stubStatefulSets(StatefulSet... items) {
        listAnyNamespace(kubernetesClient.apps().statefulSets(), new StatefulSetListBuilder().withItems(items).build());
    }

    private void stubDaemonSets(DaemonSet... items) {
        listAnyNamespace(kubernetesClient.apps().daemonSets(), new DaemonSetListBuilder().withItems(items).build());
    }

    private void stubJobs(Job... items) {
        listAnyNamespace(kubernetesClient.batch().v1().jobs(), new JobListBuilder().withItems(items).build());
    }

    private void stubCronJobs(CronJob... items) {
        listAnyNamespace(kubernetesClient.batch().v1().cronjobs(), new CronJobListBuilder().withItems(items).build());
    }

    private void stubOpenShift(DeploymentConfig... items) {
        lenient().when(kubernetesClient.hasApiGroup("apps.openshift.io", false)).thenReturn(true);
        lenient().doReturn(openShiftClient).when(kubernetesClient).adapt(OpenShiftClient.class);
        listAnyNamespace(openShiftClient.deploymentConfigs(), new DeploymentConfigListBuilder().withItems(items).build());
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

    /** Stubs {@code operation.inNamespace(namespace).list()}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void listInNamespace(MixedOperation operation, String namespace, KubernetesResourceList list) {
        NonNamespaceOperation inNamespace = mock(NonNamespaceOperation.class);
        lenient().when(inNamespace.list()).thenReturn(list);
        lenient().when(operation.inNamespace(namespace)).thenReturn(inNamespace);
    }

    // ---------------------------------------------------------------------------------------
    // Resource builders
    // ---------------------------------------------------------------------------------------

    private static LabelSelector selector(String app) {
        return new LabelSelectorBuilder().withMatchLabels(Map.of("app", app)).build();
    }

    private static PodTemplateSpec template(String containerName, String image) {
        return new PodTemplateSpecBuilder().withNewSpec()
                .addToContainers(new ContainerBuilder()
                        .withName(containerName).withImage(image)
                        .withNewResources()
                        .addToRequests("cpu", new Quantity("500m"))
                        .addToRequests("memory", new Quantity("128Mi"))
                        .addToLimits("memory", new Quantity("256Mi"))
                        .endResources()
                        .build())
                .endSpec().build();
    }

    private static Deployment deployment(String ns, String name, Integer replicas, Integer ready, Integer available) {
        return new DeploymentBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED)
                .addToLabels("tier", "backend").endMetadata()
                .withNewSpec().withReplicas(replicas).withSelector(selector(name)).withTemplate(template("main", "img:1")).endSpec()
                .withNewStatus().withReadyReplicas(ready).withAvailableReplicas(available).endStatus()
                .build();
    }

    private static StatefulSet statefulSet(String ns, String name, Integer replicas, Integer ready) {
        return new StatefulSetBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED).endMetadata()
                .withNewSpec().withReplicas(replicas).withSelector(selector(name)).withTemplate(template("db", "pg:16")).endSpec()
                .withNewStatus().withReadyReplicas(ready).endStatus()
                .build();
    }

    private static DaemonSet daemonSet(String ns, String name, Integer desired, Integer ready) {
        return new DaemonSetBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED).endMetadata()
                .withNewSpec().withSelector(selector(name)).withTemplate(template("agent", "agent:2")).endSpec()
                .withNewStatus().withDesiredNumberScheduled(desired).withNumberReady(ready).endStatus()
                .build();
    }

    private static DeploymentConfig deploymentConfig(String ns, String name, Integer replicas, Integer ready) {
        return new DeploymentConfigBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED).endMetadata()
                .withNewSpec().withReplicas(replicas).addToSelector("app", name).withTemplate(template("main", "web:3")).endSpec()
                .withNewStatus().withReadyReplicas(ready).endStatus()
                .build();
    }

    private static Job job(String ns, String name, Integer completions, Integer succeeded) {
        return new JobBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED).endMetadata()
                .withNewSpec().withCompletions(completions).endSpec()
                .withNewStatus().withSucceeded(succeeded).endStatus()
                .build();
    }

    private static CronJob cronJob(String ns, String name, Boolean suspend) {
        return new CronJobBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED).endMetadata()
                .withNewSpec().withSuspend(suspend).endSpec()
                .build();
    }

    private static Pod pod(String ns, String name, String app, String phase, boolean owned,
                           boolean ready, int restarts) {
        PodBuilder builder = new PodBuilder()
                .withNewMetadata().withNamespace(ns).withName(name).withCreationTimestamp(CREATED)
                .addToLabels("app", app).endMetadata()
                .withNewSpec().addNewContainer().withName("main").withImage("img:1").endContainer().endSpec()
                .withNewStatus().withPhase(phase)
                .addNewContainerStatus().withName("main").withReady(ready).withRestartCount(restarts).endContainerStatus()
                .endStatus();
        if (owned) {
            builder.editMetadata().addNewOwnerReference()
                    .withKind("ReplicaSet").withName("rs").withUid("u").withApiVersion("apps/v1")
                    .endOwnerReference().endMetadata();
        }
        return builder.build();
    }

    private static ClusterWorkload only(List<ClusterWorkload> workloads) {
        assertThat(workloads).hasSize(1);
        return workloads.get(0);
    }

    // ---------------------------------------------------------------------------------------
    // Per-resource mapping and status derivation
    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("Deployment mapping")
    class DeploymentMapping {

        @Test
        @DisplayName("Should map identity, replicas, labels, creation time and apiGroup")
        void mapsFields() {
            Deployment d = deployment(NS, "api", 3, 3, 2);

            ClusterWorkload w = service.toClusterWorkload(d, List.of());

            assertThat(w.id()).isNull();
            assertThat(w.namespace()).isEqualTo(NS);
            assertThat(w.name()).isEqualTo("api");
            assertThat(w.kind()).isEqualTo(WorkloadType.DEPLOYMENT);
            assertThat(w.apiGroup()).isEqualTo("apps");
            assertThat(w.desiredReplicas()).isEqualTo(3);
            assertThat(w.readyReplicas()).isEqualTo(3);
            assertThat(w.availableReplicas()).isEqualTo(2);
            assertThat(w.labels()).containsEntry("tier", "backend");
            assertThat(w.k8sCreatedAt()).isEqualTo(OffsetDateTime.parse(CREATED));
            assertThat(w.lastSeenAt()).isNull();
        }

        @ParameterizedTest(name = "desired={0} ready={1} -> {2}")
        @CsvSource({
                "3, 3, Healthy",
                "3, 5, Healthy",
                "0, 0, Healthy",
                "3, 0, Degraded",
                "3, 1, Scaling",
        })
        @DisplayName("Should derive status from desired and ready replicas")
        void derivesStatus(int desired, int ready, String expected) {
            assertThat(service.toClusterWorkload(deployment(NS, "api", desired, ready, ready), List.of()).status())
                    .isEqualTo(expected);
        }

        @Test
        @DisplayName("Should default to one replica and zero ready when the cluster reports neither")
        void defaultsMissingCounters() {
            Deployment d = deployment(NS, "api", null, null, null);

            ClusterWorkload w = service.toClusterWorkload(d, List.of());

            assertThat(w.desiredReplicas()).isEqualTo(1);
            assertThat(w.readyReplicas()).isZero();
            assertThat(w.status()).isEqualTo("Degraded");
        }

        @Test
        @DisplayName("Should render container resources with their units")
        void keepsResourceUnits() {
            ClusterWorkload w = service.toClusterWorkload(deployment(NS, "api", 1, 1, 1), List.of());

            ClusterWorkload.Container c = w.containers().get(0);
            assertThat(c.name()).isEqualTo("main");
            assertThat(c.image()).isEqualTo("img:1");
            assertThat(c.resourcesRequests()).containsEntry("cpu", "500m").containsEntry("memory", "128Mi");
            assertThat(c.resourcesLimits()).containsExactly(Map.entry("memory", "256Mi"));
        }
    }

    @Nested
    @DisplayName("Pod correlation")
    class PodCorrelation {

        @Test
        @DisplayName("Should correlate pods by label selector and sort their names")
        void correlatesBySelector() {
            Deployment d = deployment(NS, "api", 2, 2, 2);
            List<Pod> pods = List.of(
                    pod(NS, "api-b", "api", "Running", true, true, 0),
                    pod(NS, "api-a", "api", "Running", true, true, 0));

            ClusterWorkload w = service.toClusterWorkload(d, pods);

            assertThat(w.podNames()).containsExactly("api-a", "api-b");
        }

        @Test
        @DisplayName("Should not claim the pods of a workload whose name merely starts with this one")
        void doesNotMatchByNamePrefix() {
            Deployment d = deployment(NS, "api", 1, 1, 1);
            List<Pod> pods = List.of(
                    pod(NS, "api-7d9f", "api", "Running", true, true, 0),
                    pod(NS, "api-worker-5c4d", "api-worker", "Running", true, true, 0));

            assertThat(service.toClusterWorkload(d, pods).podNames()).containsExactly("api-7d9f");
        }

        @Test
        @DisplayName("Should take readiness from every pod and sum restart counts")
        void aggregatesAcrossPods() {
            Deployment d = deployment(NS, "api", 2, 2, 2);
            List<Pod> pods = List.of(
                    pod(NS, "api-a", "api", "Running", true, true, 2),
                    pod(NS, "api-b", "api", "Running", true, false, 3));

            ClusterWorkload.Container c = service.toClusterWorkload(d, pods).containers().get(0);

            assertThat(c.ready()).isFalse();
            assertThat(c.restartCount()).isEqualTo(5);
        }

        @Test
        @DisplayName("Should report a container ready when all correlated pods are ready")
        void readyWhenAllPodsReady() {
            Deployment d = deployment(NS, "api", 2, 2, 2);
            List<Pod> pods = List.of(
                    pod(NS, "api-a", "api", "Running", true, true, 1),
                    pod(NS, "api-b", "api", "Running", true, true, 0));

            assertThat(service.toClusterWorkload(d, pods).containers().get(0).ready()).isTrue();
        }

        @Test
        @DisplayName("Should report not ready with zero restarts when no pods exist")
        void noPods() {
            ClusterWorkload.Container c =
                    service.toClusterWorkload(deployment(NS, "api", 0, 0, 0), List.of()).containers().get(0);

            assertThat(c.ready()).isFalse();
            assertThat(c.restartCount()).isZero();
        }

        @Test
        @DisplayName("Should not match any pod when the controller has no selector")
        void emptySelectorMatchesNothing() {
            Deployment d = deployment(NS, "api", 1, 1, 1);
            d.getSpec().setSelector(new LabelSelector());
            List<Pod> pods = List.of(pod(NS, "api-a", "api", "Running", true, true, 0));

            assertThat(service.toClusterWorkload(d, pods).podNames()).isEmpty();
        }

        @Test
        @DisplayName("Should evaluate In and DoesNotExist match expressions")
        void matchExpressions() {
            LabelSelector selector = new LabelSelectorBuilder()
                    .addNewMatchExpression().withKey("app").withOperator("In").withValues("api", "web").endMatchExpression()
                    .addNewMatchExpression().withKey("canary").withOperator("DoesNotExist").endMatchExpression()
                    .build();
            Pod api = pod(NS, "api-a", "api", "Running", true, true, 0);
            Pod other = pod(NS, "db-a", "db", "Running", true, true, 0);
            Pod canary = pod(NS, "api-c", "api", "Running", true, true, 0);
            canary.getMetadata().getLabels().put("canary", "true");

            assertThat(WorkloadDiscoveryService.matches(selector, api)).isTrue();
            assertThat(WorkloadDiscoveryService.matches(selector, other)).isFalse();
            assertThat(WorkloadDiscoveryService.matches(selector, canary)).isFalse();
        }

        @Test
        @DisplayName("Should evaluate NotIn and Exists match expressions")
        void notInAndExists() {
            LabelSelector selector = new LabelSelectorBuilder()
                    .addNewMatchExpression().withKey("app").withOperator("NotIn").withValues("db").endMatchExpression()
                    .addNewMatchExpression().withKey("app").withOperator("Exists").endMatchExpression()
                    .build();

            assertThat(WorkloadDiscoveryService.matches(selector, pod(NS, "a", "api", "Running", true, true, 0))).isTrue();
            assertThat(WorkloadDiscoveryService.matches(selector, pod(NS, "b", "db", "Running", true, true, 0))).isFalse();
        }
    }

    @Nested
    @DisplayName("Other kinds")
    class OtherKinds {

        @Test
        @DisplayName("StatefulSet: Healthy when ready >= desired, otherwise Degraded")
        void mapsStatefulSet() {
            ClusterWorkload healthy = service.toClusterWorkload(statefulSet(NS, "db", 2, 2), List.of());
            ClusterWorkload degraded = service.toClusterWorkload(statefulSet(NS, "db", 2, 1), List.of());

            assertThat(healthy.kind()).isEqualTo(WorkloadType.STATEFULSET);
            assertThat(healthy.apiGroup()).isEqualTo("apps");
            assertThat(healthy.status()).isEqualTo("Healthy");
            assertThat(degraded.status()).isEqualTo("Degraded");
            assertThat(degraded.availableReplicas()).isEqualTo(1);
        }

        @Test
        @DisplayName("DaemonSet: replicas come from the status, Degraded when not all are ready")
        void mapsDaemonSet() {
            ClusterWorkload healthy = service.toClusterWorkload(daemonSet(NS, "agent", 3, 3), List.of());
            ClusterWorkload degraded = service.toClusterWorkload(daemonSet(NS, "agent", 3, 2), List.of());

            assertThat(healthy.kind()).isEqualTo(WorkloadType.DAEMONSET);
            assertThat(healthy.desiredReplicas()).isEqualTo(3);
            assertThat(healthy.status()).isEqualTo("Healthy");
            assertThat(degraded.status()).isEqualTo("Degraded");
        }

        @Test
        @DisplayName("DeploymentConfig: apps.openshift.io group, pods correlated by the plain selector map")
        void mapsDeploymentConfig() {
            Pod p = pod(NS, "web-1-abc", "web", "Running", true, true, 1);

            ClusterWorkload w = service.toClusterWorkload(deploymentConfig(NS, "web", 2, 2), List.of(p));

            assertThat(w.kind()).isEqualTo(WorkloadType.DEPLOYMENTCONFIG);
            assertThat(w.apiGroup()).isEqualTo("apps.openshift.io");
            assertThat(w.status()).isEqualTo("Healthy");
            assertThat(w.podNames()).containsExactly("web-1-abc");
            assertThat(w.containers().get(0).restartCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("Job: Completed once the completions are reached, otherwise Running")
        void mapsJob() {
            ClusterWorkload done = service.toClusterWorkload(job(NS, "migrate", 1, 1));
            ClusterWorkload running = service.toClusterWorkload(job(NS, "migrate", 3, 1));
            ClusterWorkload fresh = service.toClusterWorkload(job(NS, "migrate", null, null));

            assertThat(done.kind()).isEqualTo(WorkloadType.JOB);
            assertThat(done.apiGroup()).isEqualTo("batch");
            assertThat(done.status()).isEqualTo("Completed");
            assertThat(running.status()).isEqualTo("Running");
            assertThat(running.desiredReplicas()).isEqualTo(3);
            assertThat(fresh.status()).isEqualTo("Running");
            assertThat(fresh.containers()).isEmpty();
        }

        @Test
        @DisplayName("CronJob: Suspended or Active")
        void mapsCronJob() {
            assertThat(service.toClusterWorkload(cronJob(NS, "nightly", true)).status()).isEqualTo("Suspended");
            assertThat(service.toClusterWorkload(cronJob(NS, "nightly", false)).status()).isEqualTo("Active");
            assertThat(service.toClusterWorkload(cronJob(NS, "nightly", null)).status()).isEqualTo("Active");
            assertThat(service.toClusterWorkload(cronJob(NS, "nightly", null)).kind()).isEqualTo(WorkloadType.CRONJOB);
        }

        @Test
        @DisplayName("Pod: status is the phase, core API group, own name as pod name")
        void mapsPod() {
            Pod running = pod(NS, "tool", "tool", "Running", false, true, 4);
            Pod pending = pod(NS, "tool2", "tool", "Pending", false, false, 0);

            ClusterWorkload w = service.toClusterWorkload(running);

            assertThat(w.kind()).isEqualTo(WorkloadType.POD);
            assertThat(w.apiGroup()).isEmpty();
            assertThat(w.status()).isEqualTo("Running");
            assertThat(w.readyReplicas()).isEqualTo(1);
            assertThat(w.podNames()).containsExactly("tool");
            assertThat(w.containers().get(0).restartCount()).isEqualTo(4);
            assertThat(service.toClusterWorkload(pending).status()).isEqualTo("Pending");
            assertThat(service.toClusterWorkload(pending).readyReplicas()).isZero();
        }

        @Test
        @DisplayName("Pod without a phase is Unknown")
        void podWithoutPhase() {
            Pod p = new PodBuilder().withNewMetadata().withNamespace(NS).withName("x").endMetadata().build();

            assertThat(service.toClusterWorkload(p).status()).isEqualTo("Unknown");
        }

        @Test
        @DisplayName("Should map an unparseable creation timestamp to null instead of failing")
        void badTimestamp() {
            Job j = job(NS, "j", 1, 1);
            j.getMetadata().setCreationTimestamp("not-a-date");

            assertThat(service.toClusterWorkload(j).k8sCreatedAt()).isNull();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Discovery
    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("discoverWorkloads()")
    class Discover {

        @Test
        @DisplayName("Should discover all seven kinds")
        void discoversAllKinds() {
            Pod standalone = pod(NS, "debug", "debug", "Running", false, true, 0);
            Pod owned = pod(NS, "api-1", "api", "Running", true, true, 0);
            stubPods(standalone, owned);
            stubDeployments(deployment(NS, "api", 1, 1, 1));
            stubStatefulSets(statefulSet(NS, "db", 1, 1));
            stubDaemonSets(daemonSet(NS, "agent", 1, 1));
            stubJobs(job(NS, "migrate", 1, 1));
            stubCronJobs(cronJob(NS, "nightly", false));
            stubOpenShift(deploymentConfig(NS, "web", 1, 1));

            List<ClusterWorkload> result = service.discoverWorkloads(null, null);

            assertThat(result).extracting(ClusterWorkload::kind).containsExactlyInAnyOrder(
                    WorkloadType.DEPLOYMENT, WorkloadType.STATEFULSET, WorkloadType.DAEMONSET,
                    WorkloadType.POD, WorkloadType.JOB, WorkloadType.CRONJOB, WorkloadType.DEPLOYMENTCONFIG);
            assertThat(result).filteredOn(w -> w.kind() == WorkloadType.DEPLOYMENT).singleElement()
                    .satisfies(w -> assertThat(w.podNames()).containsExactly("api-1"));
            assertThat(result).filteredOn(w -> w.kind() == WorkloadType.POD).extracting(ClusterWorkload::name)
                    .containsExactly("debug");
        }

        @Test
        @DisplayName("Should sort by namespace, then kind, then name")
        void sorts() {
            stubDeployments(
                    deployment("zeta", "a", 1, 1, 1),
                    deployment("alpha", "z", 1, 1, 1),
                    deployment("alpha", "b", 1, 1, 1));
            stubJobs(job("alpha", "a-job", 1, 1));

            assertThat(service.discoverWorkloads(null, null))
                    .extracting(w -> w.namespace() + "/" + w.kind() + "/" + w.name())
                    .containsExactly("alpha/DEPLOYMENT/b", "alpha/DEPLOYMENT/z", "alpha/JOB/a-job", "zeta/DEPLOYMENT/a");
        }

        @Test
        @DisplayName("Should return an empty list when the cluster genuinely has no workloads")
        void emptyCluster() {
            assertThat(service.discoverWorkloads(null, null)).isEmpty();
        }

        @Test
        @DisplayName("Should only list the requested kind")
        void filtersByType() {
            stubDeployments(deployment(NS, "api", 1, 1, 1));
            stubJobs(job(NS, "migrate", 1, 1));

            List<ClusterWorkload> result = service.discoverWorkloads(null, WorkloadType.JOB);

            assertThat(result).extracting(ClusterWorkload::name).containsExactly("migrate");
            verify(kubernetesClient.apps().deployments(), never()).inAnyNamespace();
            verify(kubernetesClient.pods(), never()).inAnyNamespace();
        }

        @Test
        @DisplayName("Should correlate pods of the namespace to controllers")
        void correlatesPods() {
            stubPods(pod(NS, "api-1", "api", "Running", true, true, 7));
            stubDeployments(deployment(NS, "api", 1, 1, 1));

            ClusterWorkload w = only(service.discoverWorkloads(null, WorkloadType.DEPLOYMENT));

            assertThat(w.podNames()).containsExactly("api-1");
            assertThat(w.containers().get(0).restartCount()).isEqualTo(7);
        }

        @Test
        @DisplayName("Should not correlate pods across namespaces")
        void doesNotCrossNamespaces() {
            stubPods(pod("other", "api-1", "api", "Running", true, true, 7));
            stubDeployments(deployment(NS, "api", 1, 1, 1));

            assertThat(only(service.discoverWorkloads(null, WorkloadType.DEPLOYMENT)).podNames()).isEmpty();
        }

        @Test
        @DisplayName("Should restrict every listing to the requested namespace")
        void filtersByNamespace() {
            Deployment d = deployment(NS, "api", 1, 1, 1);
            listInNamespace(kubernetesClient.apps().deployments(), NS, new DeploymentListBuilder().withItems(d).build());
            listInNamespace(kubernetesClient.pods(), NS, new PodListBuilder().build());

            List<ClusterWorkload> result = service.discoverWorkloads(NS, WorkloadType.DEPLOYMENT);

            assertThat(result).extracting(ClusterWorkload::name).containsExactly("api");
            verify(kubernetesClient.apps().deployments(), never()).inAnyNamespace();
        }

        @Test
        @DisplayName("Should treat a blank namespace as no filter")
        void blankNamespaceMeansAll() {
            stubDeployments(deployment(NS, "api", 1, 1, 1));

            assertThat(service.discoverWorkloads("  ", WorkloadType.DEPLOYMENT)).hasSize(1);
        }

        @Test
        @DisplayName("Should not track pods that have an owner as standalone workloads")
        void ownedPodsAreNotWorkloads() {
            stubPods(pod(NS, "api-1", "api", "Running", true, true, 0));

            assertThat(service.discoverWorkloads(null, WorkloadType.POD)).isEmpty();
        }
    }

    @Nested
    @DisplayName("OpenShift")
    class OpenShift {

        @Test
        @DisplayName("Should skip DeploymentConfigs quietly on a non-OpenShift cluster")
        void skipsOnKubernetes() {
            stubDeployments(deployment(NS, "api", 1, 1, 1));

            List<ClusterWorkload> result = service.discoverWorkloads(null, null);

            assertThat(result).extracting(ClusterWorkload::kind).containsExactly(WorkloadType.DEPLOYMENT);
            verify(kubernetesClient, never()).adapt(OpenShiftClient.class);
        }

        @Test
        @DisplayName("Should return nothing for a DeploymentConfig filter on a non-OpenShift cluster")
        void emptyForDeploymentConfigFilter() {
            assertThat(service.discoverWorkloads(null, WorkloadType.DEPLOYMENTCONFIG)).isEmpty();
        }

        @Test
        @DisplayName("Should discover DeploymentConfigs on OpenShift")
        void discoversOnOpenShift() {
            stubOpenShift(deploymentConfig(NS, "web", 2, 1));

            ClusterWorkload w = only(service.discoverWorkloads(null, WorkloadType.DEPLOYMENTCONFIG));

            assertThat(w.name()).isEqualTo("web");
            assertThat(w.status()).isEqualTo("Degraded");
        }

        @Test
        @DisplayName("Should propagate a failing API-group lookup instead of assuming a non-OpenShift cluster")
        void apiGroupLookupFailureThrows() {
            KubernetesClientException failure = new KubernetesClientException("discovery failed");
            lenient().when(kubernetesClient.hasApiGroup("apps.openshift.io", false)).thenThrow(failure);

            assertThatThrownBy(() -> service.discoverWorkloads(null, null))
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure);
        }

        @Test
        @DisplayName("Should propagate a failing DeploymentConfig listing")
        void deploymentConfigListFailureThrows() {
            stubOpenShift();
            KubernetesClientException failure = new KubernetesClientException("forbidden");
            failListAnyNamespace(openShiftClient.deploymentConfigs(), failure);

            assertThatThrownBy(() -> service.discoverWorkloads(null, WorkloadType.DEPLOYMENTCONFIG))
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure);
        }
    }

    @Nested
    @DisplayName("Failures")
    class Failures {

        @Test
        @DisplayName("Should surface a failing Deployment listing as ClusterDiscoveryException, not partial results")
        void deploymentListFailureThrows() {
            KubernetesClientException failure = new KubernetesClientException("connection refused");
            stubJobs(job(NS, "migrate", 1, 1));
            failListAnyNamespace(kubernetesClient.apps().deployments(), failure);

            assertThatThrownBy(() -> service.discoverWorkloads(null, null))
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure)
                    .extracting(e -> ((ClusterDiscoveryException) e).getErrorType())
                    .isEqualTo("KubernetesClientException");
        }

        @Test
        @DisplayName("Should surface a failing Pod listing")
        void podListFailureThrows() {
            failListAnyNamespace(kubernetesClient.pods(), new KubernetesClientException("timeout"));

            assertThatThrownBy(() -> service.discoverWorkloads(null, null))
                    .isInstanceOf(ClusterDiscoveryException.class);
        }

        @Test
        @DisplayName("Should surface a failing Job listing")
        void jobListFailureThrows() {
            failListAnyNamespace(kubernetesClient.batch().v1().jobs(), new KubernetesClientException("boom"));

            assertThatThrownBy(() -> service.discoverWorkloads(null, WorkloadType.JOB))
                    .isInstanceOf(ClusterDiscoveryException.class);
        }

        @Test
        @DisplayName("Should surface a failure to map a workload, not skip it")
        void mappingFailureThrows() {
            Deployment broken = new DeploymentBuilder().build(); // no metadata, no spec
            stubDeployments(broken);

            assertThatThrownBy(() -> service.discoverWorkloads(null, WorkloadType.DEPLOYMENT))
                    .isInstanceOf(ClusterDiscoveryException.class);
        }
    }

    @Nested
    @DisplayName("toDto()")
    class ToDto {

        @Test
        @DisplayName("Should map every field, compute age and carry the containers")
        void mapsDto() {
            ClusterWorkload workload = service.toClusterWorkload(deployment(NS, "api", 2, 2, 2),
                    List.of(pod(NS, "api-1", "api", "Running", true, true, 3)));

            WorkloadDto dto = service.toDto(workload, NOW);

            assertThat(dto.name()).isEqualTo("api");
            assertThat(dto.namespace()).isEqualTo(NS);
            assertThat(dto.kind()).isEqualTo(WorkloadType.DEPLOYMENT);
            assertThat(dto.apiGroup()).isEqualTo("apps");
            assertThat(dto.status()).isEqualTo("Healthy");
            assertThat(dto.desiredReplicas()).isEqualTo(2);
            assertThat(dto.readyReplicas()).isEqualTo(2);
            assertThat(dto.availableReplicas()).isEqualTo(2);
            assertThat(dto.creationTimestamp()).isEqualTo(OffsetDateTime.parse(CREATED));
            assertThat(dto.age()).isEqualTo("3d4h");
            assertThat(dto.labels()).containsEntry("tier", "backend");
            assertThat(dto.podNames()).containsExactly("api-1");
            assertThat(dto.containers()).singleElement().satisfies(c -> {
                assertThat(c.name()).isEqualTo("main");
                assertThat(c.image()).isEqualTo("img:1");
                assertThat(c.ready()).isTrue();
                assertThat(c.restartCount()).isEqualTo(3);
                assertThat(c.resourcesRequests()).containsEntry("cpu", "500m");
                assertThat(c.resourcesLimits()).containsEntry("memory", "256Mi");
            });
        }

        @Test
        @DisplayName("Should report unknown age when the creation time is missing")
        void unknownAge() {
            Job j = job(NS, "j", 1, 1);
            j.getMetadata().setCreationTimestamp(null);

            assertThat(service.toDto(service.toClusterWorkload(j), NOW).age()).isEqualTo("unknown");
        }
    }
}
