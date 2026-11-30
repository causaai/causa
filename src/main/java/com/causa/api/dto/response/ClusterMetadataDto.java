package com.causa.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Cluster metadata DTO — identifies the cluster an inventory was discovered from.
 *
 * <p>There is deliberately no cluster-type field: the OpenShift flag and version are the only
 * platform distinction the inventory needs.
 *
 * @since 0.0.8
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ClusterMetadataDto(

    @JsonProperty("api_server_url")
    String apiServerUrl,

    @JsonProperty("kubernetes_version")
    String kubernetesVersion,

    @JsonProperty("is_openshift")
    boolean openshift,

    /** {@code null} when the cluster is not OpenShift or its version could not be determined. */
    @JsonProperty("openshift_version")
    String openshiftVersion
) {}
