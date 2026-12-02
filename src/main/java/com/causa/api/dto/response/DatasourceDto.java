package com.causa.api.dto.response;

import com.causa.core.domain.ClusterEnums.DatasourceType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Datasource DTO — one entry of the cluster inventory datasource list.
 *
 * <p>{@code age} is derived at response time from {@code creation_timestamp}, so it stays correct
 * when the datasource is served from the database cache.
 *
 * @since 0.0.8
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DatasourceDto(

    @JsonProperty("name")
    String name,

    @JsonProperty("namespace")
    String namespace,

    @JsonProperty("type")
    DatasourceType type,

    @JsonProperty("status")
    String status,

    @JsonProperty("provider")
    String provider,

    @JsonProperty("endpoint")
    EndpointDto endpoint,

    @JsonProperty("labels")
    Map<String, String> labels,

    @JsonProperty("creation_timestamp")
    OffsetDateTime creationTimestamp,

    @JsonProperty("age")
    String age
) {

    /**
     * In-cluster endpoint of a datasource.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EndpointDto(

        @JsonProperty("service_name")
        String serviceName,

        @JsonProperty("namespace")
        String namespace,

        @JsonProperty("port")
        Integer port,

        @JsonProperty("protocol")
        String protocol,

        @JsonProperty("cluster_ip")
        String clusterIp,

        @JsonProperty("node_port")
        Integer nodePort,

        /** Internal URL, e.g. {@code http://svc.ns.svc:9090}. */
        @JsonProperty("url")
        String url
    ) {}
}
