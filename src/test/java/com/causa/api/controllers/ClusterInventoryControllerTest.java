package com.causa.api.controllers;

import com.causa.api.dto.response.ClusterInventoryResponseDto;
import com.causa.api.dto.response.ClusterInventoryResponseDto.InventoryCountsDto;
import com.causa.api.dto.response.ClusterMetadataDto;
import com.causa.api.dto.response.DatasourceDto;
import com.causa.api.dto.response.NamespaceDto;
import com.causa.api.dto.response.WorkloadDto;
import com.causa.common.constants.InventoryConstants.Source;
import com.causa.common.exceptions.ClusterDiscoveryException;
import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.services.ClusterInventoryService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * REST tests for {@link ClusterInventoryController}.
 *
 * <p>The application runs for real (routing, JSON, query binding, exception mapping); only
 * {@link ClusterInventoryService} is mocked, so no cluster or cached data is needed.
 *
 * @since 0.0.8
 */
@QuarkusTest
@DisplayName("ClusterInventoryController Tests")
class ClusterInventoryControllerTest {

    private static final String BASE = "/api/v1/cluster";
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2026-01-07T07:30:00Z");

    @InjectMock
    ClusterInventoryService inventoryService;

    private static NamespaceDto namespaceDto() {
        return new NamespaceDto("shop", "Active", "Application", CREATED, "3d4h", Map.of("team", "a"), 1, 0);
    }

    private static WorkloadDto workloadDto() {
        return new WorkloadDto("web", "shop", WorkloadType.DEPLOYMENT, "apps", "Healthy", 2, 2, 2,
                CREATED, "3d4h", Map.of(), List.of(), List.of("web-1", "web-2"));
    }

    private static DatasourceDto datasourceDto() {
        return new DatasourceDto("prometheus-k8s", "monitoring", DatasourceType.PROMETHEUS, "Active",
                "In-Cluster Monitoring", null, Map.of(), CREATED, "3d4h");
    }

    private static ClusterInventoryResponseDto inventory(String source, ClusterMetadataDto cluster) {
        return new ClusterInventoryResponseDto(
                OffsetDateTime.parse("2026-01-10T12:00:00Z"), 12, source, cluster,
                new InventoryCountsDto(1, 1, Map.of("DEPLOYMENT", 1), 1, Map.of("PROMETHEUS", 1), 2),
                List.of(namespaceDto()), List.of(workloadDto()), List.of(datasourceDto()));
    }

    // ---------------------------------------------------------------------------------------
    // GET /inventory
    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("GET /api/v1/cluster/inventory")
    class Inventory {

        @Test
        @DisplayName("default request reads the cache: 200, JSON, payload shape, no cluster block")
        void defaultReadsCache() {
            when(inventoryService.getInventory(null, null, false)).thenReturn(inventory(Source.CACHE, null));

            given().when().get(BASE + "/inventory")
                    .then()
                    .statusCode(200)
                    .contentType("application/json")
                    .body("source", equalTo("cache"))
                    .body("timestamp", notNullValue())
                    .body("fetch_duration_ms", equalTo(12))
                    .body("cluster", nullValue())
                    .body("counts.total_namespaces", equalTo(1))
                    .body("counts.total_workloads", equalTo(1))
                    .body("counts.workloads_by_type.DEPLOYMENT", equalTo(1))
                    .body("counts.total_datasources", equalTo(1))
                    .body("counts.datasources_by_type.PROMETHEUS", equalTo(1))
                    .body("counts.total_pods", equalTo(2))
                    .body("namespaces", hasSize(1))
                    .body("namespaces[0].name", equalTo("shop"))
                    .body("namespaces[0].workload_count", equalTo(1))
                    .body("workloads[0].kind", equalTo("DEPLOYMENT"))
                    .body("workloads[0].api_group", equalTo("apps"))
                    .body("workloads[0].pod_names", hasSize(2))
                    .body("datasources[0].type", equalTo("PROMETHEUS"));
        }

        @Test
        @DisplayName("refresh=true is routed to a live refresh and returns cluster metadata")
        void refreshRoutesToLive() {
            when(inventoryService.getInventory(null, null, true))
                    .thenReturn(inventory(Source.LIVE, new ClusterMetadataDto("https://api:6443", "v1.30.1", true, "4.16.2")));

            given().queryParam("refresh", true).when().get(BASE + "/inventory")
                    .then()
                    .statusCode(200)
                    .body("source", equalTo("live"))
                    .body("cluster.api_server_url", equalTo("https://api:6443"))
                    .body("cluster.kubernetes_version", equalTo("v1.30.1"))
                    .body("cluster.is_openshift", equalTo(true))
                    .body("cluster.openshift_version", equalTo("4.16.2"));

            verify(inventoryService).getInventory(null, null, true);
        }

        @Test
        @DisplayName("refresh defaults to false when omitted")
        void refreshDefaultsToFalse() {
            when(inventoryService.getInventory(any(), any(), anyBoolean())).thenReturn(inventory(Source.CACHE, null));

            given().when().get(BASE + "/inventory").then().statusCode(200);

            verify(inventoryService).getInventory(null, null, false);
        }

        @Test
        @DisplayName("namespace and workloadType filters are parsed and passed through")
        void filtersArePassedThrough() {
            when(inventoryService.getInventory(any(), any(), anyBoolean())).thenReturn(inventory(Source.CACHE, null));

            given().queryParam("namespace", "shop").queryParam("workloadType", "statefulset")
                    .when().get(BASE + "/inventory")
                    .then().statusCode(200);

            verify(inventoryService).getInventory("shop", WorkloadType.STATEFULSET, false);
        }

        @Test
        @DisplayName("an unknown workloadType is a 400 with the offending value, and the service is not called")
        void invalidWorkloadTypeIs400() {
            given().queryParam("workloadType", "ReplicaSet")
                    .when().get(BASE + "/inventory")
                    .then()
                    .statusCode(400)
                    .contentType("application/json")
                    .body("status", equalTo(400))
                    .body("error", equalTo("Bad Request"))
                    .body("message", containsString("ReplicaSet"));

            verify(inventoryService, never()).getInventory(any(), any(), anyBoolean());
        }

        @Test
        @DisplayName("a blank workloadType means all kinds")
        void blankWorkloadTypeMeansAll() {
            when(inventoryService.getInventory(any(), any(), anyBoolean())).thenReturn(inventory(Source.CACHE, null));

            given().queryParam("workloadType", " ").when().get(BASE + "/inventory").then().statusCode(200);

            verify(inventoryService).getInventory(null, null, false);
        }

        @Test
        @DisplayName("a failed live refresh is a 502 and says so; it is not an empty 200")
        void failedRefreshIs502() {
            when(inventoryService.getInventory(null, null, true))
                    .thenThrow(new ClusterDiscoveryException("Failed to discover workloads from cluster", "KubernetesClientException"));

            given().queryParam("refresh", true).when().get(BASE + "/inventory")
                    .then()
                    .statusCode(502)
                    .body("status", equalTo(502))
                    .body("error", equalTo("Cluster Discovery Error"))
                    .body("message", containsString("workloads"));
        }
    }

    // ---------------------------------------------------------------------------------------
    // GET /namespaces, /workloads, /datasources
    // ---------------------------------------------------------------------------------------

    @Nested
    @DisplayName("list endpoints")
    class Lists {

        @Test
        @DisplayName("GET /namespaces returns the cached namespaces")
        void namespaces() {
            when(inventoryService.listNamespaces()).thenReturn(List.of(namespaceDto()));

            given().when().get(BASE + "/namespaces")
                    .then()
                    .statusCode(200)
                    .contentType("application/json")
                    .body("$", hasSize(1))
                    .body("[0].name", equalTo("shop"))
                    .body("[0].category", equalTo("Application"))
                    .body("[0].age", equalTo("3d4h"))
                    .body("[0].datasource_count", equalTo(0));
        }

        @Test
        @DisplayName("GET /workloads passes both filters to the service")
        void workloadsWithFilters() {
            when(inventoryService.listWorkloads("shop", WorkloadType.DEPLOYMENT)).thenReturn(List.of(workloadDto()));

            given().queryParam("namespace", "shop").queryParam("workloadType", "DEPLOYMENT")
                    .when().get(BASE + "/workloads")
                    .then()
                    .statusCode(200)
                    .body("$", hasSize(1))
                    .body("[0].name", equalTo("web"))
                    .body("[0].namespace", equalTo("shop"))
                    .body("[0].desired_replicas", equalTo(2))
                    .body("[0].pod_names", hasSize(2));
        }

        @Test
        @DisplayName("GET /workloads without filters means all namespaces and kinds")
        void workloadsWithoutFilters() {
            when(inventoryService.listWorkloads(null, null)).thenReturn(List.of());

            given().when().get(BASE + "/workloads").then().statusCode(200).body("$", hasSize(0));
        }

        @Test
        @DisplayName("GET /workloads with an unknown workloadType is a 400")
        void workloadsInvalidType() {
            given().queryParam("workloadType", "Foo").when().get(BASE + "/workloads")
                    .then().statusCode(400).body("message", containsString("Foo"));

            verifyNoMoreInteractions(inventoryService);
        }

        @Test
        @DisplayName("GET /datasources returns the cached datasources")
        void datasources() {
            when(inventoryService.listDatasources()).thenReturn(List.of(datasourceDto()));

            given().when().get(BASE + "/datasources")
                    .then()
                    .statusCode(200)
                    .body("$", hasSize(1))
                    .body("[0].name", equalTo("prometheus-k8s"))
                    .body("[0].type", equalTo("PROMETHEUS"))
                    .body("[0].provider", equalTo("In-Cluster Monitoring"));
        }
    }

    @Test
    @DisplayName("removed endpoints stay removed")
    void removedEndpointsAreGone() {
        given().when().get(BASE + "/summary").then().statusCode(404);
        given().when().get(BASE + "/events/recent").then().statusCode(404);
        given().when().post(BASE + "/benchmark/reflect").then().statusCode(404);
    }

    @Test
    @DisplayName("the workloadType is matched case-insensitively and by Kubernetes kind")
    void workloadTypeAcceptsKind() {
        when(inventoryService.listWorkloads(eq(null), eq(WorkloadType.CRONJOB))).thenReturn(List.of());

        given().queryParam("workloadType", "CronJob").when().get(BASE + "/workloads").then().statusCode(200);

        verify(inventoryService).listWorkloads(null, WorkloadType.CRONJOB);
    }
}
