package com.causa.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Namespace DTO — one entry of the cluster inventory namespace list.
 *
 * <p>{@code age} is derived at response time from {@code creation_timestamp}, so it stays correct
 * when the namespace is served from the database cache.
 *
 * @since 0.0.8
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NamespaceDto(

    @JsonProperty("name")
    String name,

    @JsonProperty("status")
    String status,

    @JsonProperty("category")
    String category,

    @JsonProperty("creation_timestamp")
    OffsetDateTime creationTimestamp,

    @JsonProperty("age")
    String age,

    @JsonProperty("labels")
    Map<String, String> labels,

    @JsonProperty("workload_count")
    int workloadCount,

    @JsonProperty("datasource_count")
    int datasourceCount
) {}
