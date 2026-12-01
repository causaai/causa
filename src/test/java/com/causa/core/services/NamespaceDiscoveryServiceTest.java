package com.causa.core.services;

import com.causa.api.dto.response.NamespaceDto;
import com.causa.common.constants.InventoryConstants.NamespaceCategory;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.core.domain.ClusterNamespace;
import io.fabric8.kubernetes.api.model.Namespace;
import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.api.model.NamespaceList;
import io.fabric8.kubernetes.api.model.NamespaceListBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link NamespaceDiscoveryService}.
 *
 * <p>The Kubernetes client is mocked with Mockito — no cluster or mock API server is needed.
 *
 * @since 0.0.8
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("NamespaceDiscoveryService Tests")
class NamespaceDiscoveryServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private KubernetesClient kubernetesClient;

    private NamespaceDiscoveryService service;

    @BeforeEach
    void setUp() {
        service = new NamespaceDiscoveryService(kubernetesClient);
    }

    private static Namespace namespace(String name, String phase, String created, Map<String, String> labels) {
        NamespaceBuilder builder = new NamespaceBuilder()
                .withNewMetadata().withName(name).withCreationTimestamp(created).withLabels(labels).endMetadata();
        if (phase != null) {
            builder.withNewStatus().withPhase(phase).endStatus();
        }
        return builder.build();
    }

    private static NamespaceList listOf(Namespace... items) {
        return new NamespaceListBuilder().withItems(items).build();
    }

    @Nested
    @DisplayName("categorize()")
    class Categorize {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({
                // System
                "default,                 System",
                "kube-system,             System",
                "kube-public,             System",
                "kube-node-lease,         System",
                "local-path-storage,      System",
                // Observability
                "monitoring,              Observability",
                "observability,           Observability",
                "prometheus,              Observability",
                "grafana,                 Observability",
                "openshift-monitoring,    Observability",
                "openshift-user-workload-monitoring, Observability",
                // Causa Control Plane
                "causa,                   Causa Control Plane",
                "jafra,                   Causa Control Plane",
                "openshift-tuning,        Causa Control Plane",
                "olm,                     Causa Control Plane",
                "operators,               Causa Control Plane",
                "cert-manager,            Causa Control Plane",
                // OpenShift System
                "openshift,               OpenShift System",
                "openshift-etcd,          OpenShift System",
                "openshift-ingress,       OpenShift System",
                // Application
                "my-app,                  Application",
                "payments,                Application",
        })
        @DisplayName("Should classify by exact name or prefix")
        void classifiesByExactNameOrPrefix(String name, String expected) {
            assertThat(NamespaceDiscoveryService.categorize(name)).isEqualTo(expected);
        }

        @ParameterizedTest(name = "{0} stays Application")
        @CsvSource({
                "causa-shop",
                "my-causa",
                "causality",
                "jafra-demo",
                "team-monitoring",
                "monitoring-dashboard",
                "prometheus-demo",
                "grafana-labs",
                "my-observability-app",
                "default-app",
                "olm-test",
                "myopenshift",
                "not-kube-system",
                "kube",
        })
        @DisplayName("Should not classify look-alike user namespaces by substring")
        void doesNotMatchBySubstring(String name) {
            assertThat(NamespaceDiscoveryService.categorize(name)).isEqualTo(NamespaceCategory.APPLICATION);
        }

        @Test
        @DisplayName("Should be case-insensitive")
        void isCaseInsensitive() {
            assertThat(NamespaceDiscoveryService.categorize("Kube-System")).isEqualTo(NamespaceCategory.SYSTEM);
            assertThat(NamespaceDiscoveryService.categorize("DEFAULT")).isEqualTo(NamespaceCategory.SYSTEM);
            assertThat(NamespaceDiscoveryService.categorize("OpenShift-Etcd")).isEqualTo(NamespaceCategory.OPENSHIFT_SYSTEM);
        }
    }

    @Nested
    @DisplayName("calculateAge()")
    class CalculateAge {

        private String age(String created) {
            return NamespaceDiscoveryService.calculateAge(OffsetDateTime.parse(created), NOW);
        }

        @Test
        @DisplayName("Should format days and hours")
        void formatsDays() {
            assertThat(age("2026-01-07T07:30:00Z")).isEqualTo("3d4h");
        }

        @Test
        @DisplayName("Should format hours and minutes under a day")
        void formatsHours() {
            assertThat(age("2026-01-10T06:48:00Z")).isEqualTo("5h12m");
        }

        @Test
        @DisplayName("Should format minutes under an hour")
        void formatsMinutes() {
            assertThat(age("2026-01-10T11:53:00Z")).isEqualTo("7m");
        }

        @Test
        @DisplayName("Should format a brand-new namespace as 0m")
        void formatsZero() {
            assertThat(age("2026-01-10T12:00:00Z")).isEqualTo("0m");
        }

        @Test
        @DisplayName("Should keep whole days when hours are zero")
        void keepsZeroHours() {
            assertThat(age("2026-01-09T12:00:00Z")).isEqualTo("1d0h");
        }

        @Test
        @DisplayName("Should clamp a future creation time (clock skew) to 0m")
        void clampsFutureTimestamp() {
            assertThat(age("2026-01-10T12:05:00Z")).isEqualTo("0m");
        }

        @Test
        @DisplayName("Should honour the offset of the creation timestamp")
        void honoursOffset() {
            assertThat(age("2026-01-10T13:30:00+02:00")).isEqualTo("30m");
        }

        @Test
        @DisplayName("Should return unknown when there is no creation timestamp")
        void unknownWhenNull() {
            assertThat(NamespaceDiscoveryService.calculateAge(null, NOW)).isEqualTo("unknown");
        }
    }

    @Nested
    @DisplayName("toClusterNamespace()")
    class ToClusterNamespace {

        @Test
        @DisplayName("Should map name, phase, category, creation time and labels")
        void mapsAllFields() {
            Namespace ns = namespace("kube-system", "Active", "2026-01-01T10:15:30Z", Map.of("a", "b"));

            ClusterNamespace result = service.toClusterNamespace(ns);

            assertThat(result.id()).isNull();
            assertThat(result.name()).isEqualTo("kube-system");
            assertThat(result.status()).isEqualTo("Active");
            assertThat(result.category()).isEqualTo("System");
            assertThat(result.k8sCreatedAt()).isEqualTo(OffsetDateTime.of(2026, 1, 1, 10, 15, 30, 0, ZoneOffset.UTC));
            assertThat(result.labels()).containsExactly(Map.entry("a", "b"));
            assertThat(result.lastSeenAt()).isNull();
        }

        @Test
        @DisplayName("Should preserve a Terminating phase")
        void preservesTerminating() {
            Namespace ns = namespace("going-away", "Terminating", "2026-01-01T00:00:00Z", null);

            assertThat(service.toClusterNamespace(ns).status()).isEqualTo("Terminating");
        }

        @Test
        @DisplayName("Should default to Active when the namespace has no status")
        void defaultsPhaseToActive() {
            Namespace ns = namespace("no-status", null, "2026-01-01T00:00:00Z", null);

            assertThat(service.toClusterNamespace(ns).status()).isEqualTo("Active");
        }

        @Test
        @DisplayName("Should map missing labels to an empty map")
        void nullLabelsBecomeEmpty() {
            Namespace ns = namespace("no-labels", "Active", "2026-01-01T00:00:00Z", null);

            assertThat(service.toClusterNamespace(ns).labels()).isEmpty();
        }

        @Test
        @DisplayName("Should map a missing creation timestamp to null")
        void nullCreationTimestamp() {
            Namespace ns = namespace("no-ts", "Active", null, null);

            assertThat(service.toClusterNamespace(ns).k8sCreatedAt()).isNull();
        }

        @Test
        @DisplayName("Should map an unparseable creation timestamp to null instead of failing")
        void unparseableCreationTimestamp() {
            Namespace ns = namespace("bad-ts", "Active", "not-a-date", null);

            assertThat(service.toClusterNamespace(ns).k8sCreatedAt()).isNull();
        }
    }

    @Nested
    @DisplayName("toDto()")
    class ToDto {

        @Test
        @DisplayName("Should compute age from the creation time and carry the counts")
        void mapsDto() {
            ClusterNamespace domain = new ClusterNamespace(null, "my-app", "Active", "Application",
                    OffsetDateTime.parse("2026-01-07T07:30:00Z"), Map.of("env", "prod"), null, null, null);

            NamespaceDto dto = service.toDto(domain, 4, 2, NOW);

            assertThat(dto.name()).isEqualTo("my-app");
            assertThat(dto.status()).isEqualTo("Active");
            assertThat(dto.category()).isEqualTo("Application");
            assertThat(dto.creationTimestamp()).isEqualTo(OffsetDateTime.parse("2026-01-07T07:30:00Z"));
            assertThat(dto.age()).isEqualTo("3d4h");
            assertThat(dto.labels()).containsEntry("env", "prod");
            assertThat(dto.workloadCount()).isEqualTo(4);
            assertThat(dto.datasourceCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("Should report unknown age when the creation time is missing")
        void unknownAge() {
            ClusterNamespace domain = new ClusterNamespace(null, "x", "Active", "Application",
                    null, null, null, null, null);

            assertThat(service.toDto(domain, 0, 0, NOW).age()).isEqualTo("unknown");
        }
    }

    @Nested
    @DisplayName("discoverNamespaces()")
    class DiscoverNamespaces {

        @Test
        @DisplayName("Should return all namespaces sorted by name")
        void returnsSortedNamespaces() {
            when(kubernetesClient.namespaces().list()).thenReturn(listOf(
                    namespace("zeta", "Active", "2026-01-01T00:00:00Z", null),
                    namespace("kube-system", "Active", "2026-01-01T00:00:00Z", null),
                    namespace("alpha", "Active", "2026-01-01T00:00:00Z", null)));

            List<ClusterNamespace> result = service.discoverNamespaces();

            assertThat(result).extracting(ClusterNamespace::name).containsExactly("alpha", "kube-system", "zeta");
            assertThat(result).extracting(ClusterNamespace::category)
                    .containsExactly("Application", "System", "Application");
        }

        @Test
        @DisplayName("Should return an empty list when the cluster genuinely has no namespaces")
        void emptyClusterIsEmptyList() {
            when(kubernetesClient.namespaces().list()).thenReturn(listOf());

            assertThat(service.discoverNamespaces()).isEmpty();
        }

        @Test
        @DisplayName("Should surface a failing API call as ClusterDiscoveryException, not an empty list")
        void apiFailureThrows() {
            KubernetesClientException failure = new KubernetesClientException("connection refused");
            when(kubernetesClient.namespaces().list()).thenThrow(failure);

            assertThatThrownBy(() -> service.discoverNamespaces())
                    .isInstanceOf(ClusterDiscoveryException.class)
                    .hasCause(failure)
                    .extracting(e -> ((ClusterDiscoveryException) e).getErrorType())
                    .isEqualTo("KubernetesClientException");
        }

        @Test
        @DisplayName("Should surface a failure to map a namespace, not skip it")
        void mappingFailureThrows() {
            Namespace broken = new NamespaceBuilder().build(); // no metadata
            when(kubernetesClient.namespaces().list()).thenReturn(listOf(broken));

            assertThatThrownBy(() -> service.discoverNamespaces())
                    .isInstanceOf(ClusterDiscoveryException.class);
        }
    }
}
