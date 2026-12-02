package com.causa.api.controllers;

import com.causa.api.dto.response.ClusterInventoryResponseDto;
import com.causa.api.dto.response.ErrorResponse;
import com.causa.common.constants.ApiConstants.Paths.Cluster;
import com.causa.common.logging.CausaLogger;
import com.causa.common.logging.LogMessages;
import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.services.ClusterInventoryService;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.function.Function;

/**
 * Cluster Inventory REST Controller
 *
 * <p>Exposes the cluster inventory under {@code /api/v1/cluster}.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>{@code GET /api/v1/cluster/inventory}   — namespaces, workloads and datasources
 *       (optional {@code ?namespace}, {@code ?workloadType}, {@code ?refresh=true})</li>
 *   <li>{@code GET /api/v1/cluster/namespaces}  — namespaces</li>
 *   <li>{@code GET /api/v1/cluster/workloads}   — workloads (optional {@code ?namespace}, {@code ?workloadType})</li>
 *   <li>{@code GET /api/v1/cluster/datasources} — telemetry datasources</li>
 * </ul>
 *
 * <p>Every endpoint reads the PostgreSQL cache and makes no Kubernetes call, except
 * {@code /inventory?refresh=true}, which discovers from the cluster, reconciles the cache and returns
 * the live state. A failed refresh is mapped to 502 by
 * {@link com.causa.common.exceptions.GlobalExceptionMapper} and leaves the cache untouched.
 *
 * @since 0.0.8
 */
@Path(Cluster.BASE)
@Produces(MediaType.APPLICATION_JSON)
public class ClusterInventoryController {

    private static final CausaLogger log = CausaLogger.getLogger(ClusterInventoryController.class);

    private final ClusterInventoryService inventoryService;

    @Inject
    public ClusterInventoryController(ClusterInventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    /**
     * GET /api/v1/cluster/inventory
     * Returns the aggregated inventory.
     *
     * @param namespace    restrict the workload list to one namespace
     * @param workloadType restrict the workload list to one kind (e.g. {@code DEPLOYMENT} or {@code Deployment})
     * @param refresh      {@code true} to discover from the cluster and reconcile the cache first
     * @return the inventory, 400 for an unknown {@code workloadType}, or 502 if a refresh failed
     */
    @GET
    @Path(Cluster.INVENTORY_SEGMENT)
    public Response getInventory(@QueryParam(Cluster.QUERY_NAMESPACE) String namespace,
                                 @QueryParam(Cluster.QUERY_WORKLOAD_TYPE) String workloadType,
                                 @QueryParam(Cluster.QUERY_REFRESH) @DefaultValue("false") boolean refresh) {
        log.info(LogMessages.Inventory.INVENTORY_REQUEST)
            .field(Cluster.QUERY_NAMESPACE, namespace)
            .field(Cluster.QUERY_WORKLOAD_TYPE, workloadType)
            .field(Cluster.QUERY_REFRESH, refresh)
            .log();

        return withWorkloadType(workloadType, type -> {
            ClusterInventoryResponseDto inventory = inventoryService.getInventory(namespace, type, refresh);
            return Response.ok(inventory).build();
        });
    }

    /**
     * GET /api/v1/cluster/namespaces
     *
     * @return all namespaces with their workload and datasource counts
     */
    @GET
    @Path(Cluster.NAMESPACES_SEGMENT)
    public Response getNamespaces() {
        log.info(LogMessages.Inventory.NAMESPACES_REQUEST).log();
        return Response.ok(inventoryService.listNamespaces()).build();
    }

    /**
     * GET /api/v1/cluster/workloads
     *
     * @param namespace    restrict to one namespace
     * @param workloadType restrict to one kind
     * @return the matching workloads, or 400 for an unknown {@code workloadType}
     */
    @GET
    @Path(Cluster.WORKLOADS_SEGMENT)
    public Response getWorkloads(@QueryParam(Cluster.QUERY_NAMESPACE) String namespace,
                                 @QueryParam(Cluster.QUERY_WORKLOAD_TYPE) String workloadType) {
        log.info(LogMessages.Inventory.WORKLOADS_REQUEST)
            .field(Cluster.QUERY_NAMESPACE, namespace)
            .field(Cluster.QUERY_WORKLOAD_TYPE, workloadType)
            .log();

        return withWorkloadType(workloadType, type ->
            Response.ok(inventoryService.listWorkloads(namespace, type)).build());
    }

    /**
     * GET /api/v1/cluster/datasources
     *
     * @return all telemetry datasources
     */
    @GET
    @Path(Cluster.DATASOURCES_SEGMENT)
    public Response getDatasources() {
        log.info(LogMessages.Inventory.DATASOURCES_REQUEST).log();
        return Response.ok(inventoryService.listDatasources()).build();
    }

    /**
     * Parses the optional {@code workloadType} and runs {@code action} with it; a blank value means
     * "all kinds", an unknown one is a 400.
     */
    private static Response withWorkloadType(String workloadType, Function<WorkloadType, Response> action) {
        WorkloadType type = null;
        if (workloadType != null && !workloadType.isBlank()) {
            try {
                type = WorkloadType.fromString(workloadType);
            } catch (IllegalArgumentException e) {
                log.warn(LogMessages.Inventory.INVALID_WORKLOAD_TYPE)
                    .field(Cluster.QUERY_WORKLOAD_TYPE, workloadType)
                    .log();
                return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ErrorResponse.of(400, "Bad Request", e.getMessage()))
                    .build();
            }
        }
        return action.apply(type);
    }
}
