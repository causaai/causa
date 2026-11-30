package com.causa.api.dto.response;

import com.causa.core.domain.ClusterDatasource;
import com.causa.core.domain.ClusterWorkload;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Cluster inventory response DTO — returned by GET /api/v1/cluster/inventory.
 *
 * <p>{@code source} is {@code cache} for the default database read and {@code live} after
 * {@code ?refresh=true}. {@code cluster} is only populated for live responses, because describing
 * the cluster needs Kubernetes API calls and the cache path makes none.
 *
 * <p>{@code workloads} and {@code datasources} carry the domain models until their dedicated
 * response DTOs are introduced with workload and datasource discovery.
 *
 * @since 0.0.8
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ClusterInventoryResponseDto(

    @JsonProperty("timestamp")
    OffsetDateTime timestamp,

    @JsonProperty("fetch_duration_ms")
    long fetchDurationMs,

    @JsonProperty("source")
    String source,

    @JsonProperty("cluster")
    ClusterMetadataDto cluster,

    @JsonProperty("counts")
    InventoryCountsDto counts,

    @JsonProperty("namespaces")
    List<NamespaceDto> namespaces,

    @JsonProperty("workloads")
    List<ClusterWorkload> workloads,

    @JsonProperty("datasources")
    List<ClusterDatasource> datasources
) {

    /**
     * Totals for the returned inventory.
     */
    public record InventoryCountsDto(

        @JsonProperty("total_namespaces")
        int totalNamespaces,

        @JsonProperty("total_workloads")
        int totalWorkloads,

        @JsonProperty("workloads_by_type")
        Map<String, Integer> workloadsByType,

        @JsonProperty("total_datasources")
        int totalDatasources,

        @JsonProperty("datasources_by_type")
        Map<String, Integer> datasourcesByType,

        @JsonProperty("total_pods")
        int totalPods
    ) {}
}
