package com.causa.core.domain;

import com.causa.core.domain.ClusterEnums.WorkloadType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ClusterEnums / cluster domain model Tests")
class ClusterEnumsTest {

    @Nested
    @DisplayName("WorkloadType")
    class WorkloadTypeTests {

        @Test
        void hasExactlySixValues() {
            assertThat(WorkloadType.values()).containsExactly(
                    WorkloadType.DEPLOYMENT, WorkloadType.STATEFULSET, WorkloadType.DAEMONSET,
                    WorkloadType.JOB, WorkloadType.CRONJOB,
                    WorkloadType.DEPLOYMENTCONFIG);
            assertThat(Arrays.stream(WorkloadType.values()).map(WorkloadType::name)).doesNotContain("REPLICASET");
        }

        @Test
        void mapsKindAndApiGroup() {
            assertThat(WorkloadType.DEPLOYMENT.getKind()).isEqualTo("Deployment");
            assertThat(WorkloadType.DEPLOYMENT.getApiGroup()).isEqualTo("apps");
            assertThat(WorkloadType.STATEFULSET.getKind()).isEqualTo("StatefulSet");
            assertThat(WorkloadType.STATEFULSET.getApiGroup()).isEqualTo("apps");
            assertThat(WorkloadType.DAEMONSET.getKind()).isEqualTo("DaemonSet");
            assertThat(WorkloadType.DAEMONSET.getApiGroup()).isEqualTo("apps");
            assertThat(WorkloadType.JOB.getKind()).isEqualTo("Job");
            assertThat(WorkloadType.JOB.getApiGroup()).isEqualTo("batch");
            assertThat(WorkloadType.CRONJOB.getKind()).isEqualTo("CronJob");
            assertThat(WorkloadType.CRONJOB.getApiGroup()).isEqualTo("batch");
            assertThat(WorkloadType.DEPLOYMENTCONFIG.getKind()).isEqualTo("DeploymentConfig");
            assertThat(WorkloadType.DEPLOYMENTCONFIG.getApiGroup()).isEqualTo("apps.openshift.io");
        }

        @ParameterizedTest
        @ValueSource(strings = {"StatefulSet", "statefulset", "STATEFULSET", " statefulSET "})
        void fromKindIsCaseInsensitive(String kind) {
            assertThat(WorkloadType.fromKind(kind)).isEqualTo(WorkloadType.STATEFULSET);
        }

        @Test
        void fromKindResolvesEveryValue() {
            for (WorkloadType t : WorkloadType.values()) {
                assertThat(WorkloadType.fromKind(t.getKind())).isEqualTo(t);
                assertThat(WorkloadType.fromKind(t.getKind().toLowerCase())).isEqualTo(t);
            }
        }

        @ParameterizedTest
        @ValueSource(strings = {"CRONJOB", "cronjob", "CronJob", "cronJOB"})
        void fromStringAcceptsNameOrKindCaseInsensitive(String value) {
            assertThat(WorkloadType.fromString(value)).isEqualTo(WorkloadType.CRONJOB);
        }

        @ParameterizedTest
        @ValueSource(strings = {"ReplicaSet", "REPLICASET", "Service", "deployments", "apps"})
        void rejectsUnknownValues(String value) {
            assertThatThrownBy(() -> WorkloadType.fromKind(value))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(value);
            assertThatThrownBy(() -> WorkloadType.fromString(value))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(value);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {" ", "\t"})
        void rejectsNullAndBlank(String value) {
            assertThatThrownBy(() -> WorkloadType.fromKind(value)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> WorkloadType.fromString(value)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("Domain models")
    class ModelTests {

        @Test
        void namespaceDefaultsNullLabelsAndIsImmutable() {
            ClusterNamespace ns = new ClusterNamespace(null, "default", "Active", "System",
                    null, null, null, null, null);
            assertThat(ns.labels()).isEmpty();
            assertThatThrownBy(() -> ns.labels().put("a", "b")).isInstanceOf(UnsupportedOperationException.class);
        }

        @Test
        void namespaceRequiresName() {
            assertThatThrownBy(() -> new ClusterNamespace(null, null, "Active", "System",
                    null, null, null, null, null)).isInstanceOf(NullPointerException.class);
        }

        @Test
        void workloadDefaultsApiGroupFromKindAndLabels() {
            ClusterWorkload w = new ClusterWorkload(null, "ns", "api", WorkloadType.CRONJOB, null, "Active",
                    0, 0, 0, null, null, null, null, null);
            assertThat(w.apiGroup()).isEqualTo("batch");
            assertThat(w.labels()).isEmpty();
            assertThatThrownBy(() -> w.labels().put("a", "b")).isInstanceOf(UnsupportedOperationException.class);
        }

        @Test
        void workloadRequiresIdentityFields() {
            assertThatThrownBy(() -> new ClusterWorkload(null, "ns", "n", null, "apps", "Healthy",
                    0, 0, 0, null, null, null, null, null)).isInstanceOf(NullPointerException.class);
        }

        @Test
        void podDefaultsNullCollectionsAndRequiresIdentity() {
            ClusterPod pod = new ClusterPod(null, "ns", "p", null, "Running", null, null, null, null,
                    null, null, null, null, null, null, null);
            assertThat(pod.containers()).isEmpty();
            assertThat(pod.labels()).isEmpty();
            assertThatThrownBy(() -> new ClusterPod(null, "ns", null, null, "Running", null, null, null, null,
                    null, null, null, null, null, null, null)).isInstanceOf(NullPointerException.class);
        }

        @Test
        void podContainerValidatesRestartCount() {
            assertThatThrownBy(() -> new ClusterPod.Container("c", "img", true, -1, "Running", null, null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(new ClusterPod.Container("c", "img", true, 0, "Running", null, null).restartCount()).isZero();
        }
    }
}
