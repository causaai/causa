package com.causa.api.dto.response;

import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Workload DTO — one entry of the cluster inventory workload list.
 *
 * <p>{@code age} is derived at response time from {@code creation_timestamp}, so it stays correct
 * when the workload is served from the database cache.
 *
 * @since 0.0.8
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorkloadDto(

    @JsonProperty("name")
    String name,

    @JsonProperty("namespace")
    String namespace,

    @JsonProperty("kind")
    WorkloadType kind,

    /** Empty string for the core API group (Pods). */
    @JsonProperty("api_group")
    String apiGroup,

    @JsonProperty("status")
    String status,

    @JsonProperty("desired_replicas")
    int desiredReplicas,

    @JsonProperty("ready_replicas")
    int readyReplicas,

    @JsonProperty("available_replicas")
    int availableReplicas,

    @JsonProperty("creation_timestamp")
    OffsetDateTime creationTimestamp,

    @JsonProperty("age")
    String age,

    @JsonProperty("labels")
    Map<String, String> labels,

    @JsonProperty("containers")
    List<ContainerDto> containers,

    @JsonProperty("pod_names")
    List<String> podNames
) {

    /**
     * Container details of a workload.
     *
     * <p>Image, requests and limits come from the workload's pod template. {@code ready} and
     * {@code restart_count} come from the correlated pods, aggregated across them.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContainerDto(

        @JsonProperty("name")
        String name,

        @JsonProperty("image")
        String image,

        @JsonProperty("ready")
        boolean ready,

        @JsonProperty("restart_count")
        int restartCount,

        @JsonProperty("resources_requests")
        Map<String, String> resourcesRequests,

        @JsonProperty("resources_limits")
        Map<String, String> resourcesLimits
    ) {}
}
