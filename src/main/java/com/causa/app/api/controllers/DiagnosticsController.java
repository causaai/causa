package com.causa.app.api.controllers;

import com.causa.app.api.dto.response.DiagnosticDetailResponse;
import com.causa.app.api.dto.response.DiagnosticListItemResponse;
import com.causa.app.api.dto.response.ErrorResponse;
import com.causa.app.common.constants.ApiConstants;
import com.causa.app.common.logging.CausaLogger;
import com.causa.app.core.domain.Alert;
import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.PageRequest;
import com.causa.app.core.domain.PageResult;
import com.causa.app.core.ports.AlertRepository;
import com.causa.app.core.services.DiagnosticService;

import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;
import java.util.Optional;

/**
 * Diagnostics API controller.
 *
 * <ul>
 *   <li>{@code GET /api/v1/diagnostics}        — paginated list of diagnostics</li>
 *   <li>{@code GET /api/v1/diagnostics/{id}}   — full diagnostic detail</li>
 * </ul>
 */
@Path(ApiConstants.Paths.Diagnostics.BASE)
@Produces(MediaType.APPLICATION_JSON)
public class DiagnosticsController {

    private static final CausaLogger log = CausaLogger.getLogger(DiagnosticsController.class);

    private final DiagnosticService diagnosticService;
    private final AlertRepository alertRepository;
    private final String clusterName;

    @Inject
    public DiagnosticsController(DiagnosticService diagnosticService,
                                 AlertRepository alertRepository,
                                 @ConfigProperty(name = "causa.cluster.name", defaultValue = "default")
                                 String clusterName) {
        this.diagnosticService = diagnosticService;
        this.alertRepository   = alertRepository;
        this.clusterName       = clusterName;
    }

    /**
     * GET /api/v1/diagnostics
     * Lists diagnostics with optional workload/namespace filters and pagination.
     */
    @GET
    public Response listDiagnostics(
            @QueryParam(ApiConstants.Paths.Pagination.QUERY_PAGE)      @DefaultValue("1")                                              int page,
            @QueryParam(ApiConstants.Paths.Pagination.QUERY_PAGE_SIZE) @DefaultValue(ApiConstants.Paths.Pagination.DEFAULT_PAGE_SIZE) int pageSize,
            @QueryParam(ApiConstants.Paths.Diagnostics.QUERY_WORKLOAD)  String workloadName,
            @QueryParam(ApiConstants.Paths.Diagnostics.QUERY_NAMESPACE) String namespace) {

        log.info("GET /api/v1/diagnostics")
            .field("page", page)
            .field("page_size", pageSize)
            .log();

        Diagnostic.Filter filter = new Diagnostic.Filter(workloadName, namespace);
        PageResult<Diagnostic> result = diagnosticService.listDiagnostics(filter, PageRequest.of(page, pageSize));

        List<DiagnosticListItemResponse> items = result.items().stream()
            .map(d -> {
                Alert alert = alertRepository.findById(d.getAlertId()).orElse(null);
                // Ticket tracker is empty until a ticketing integration exists
                return DiagnosticListItemResponse.from(d, alert, clusterName);
            })
            .toList();

        PageResult<DiagnosticListItemResponse> response = PageResult.of(
            items,
            result.page(),
            result.pageSize(),
            result.total()
        );

        log.info("Returned diagnostics list")
            .field("count", items.size())
            .field("total", result.total())
            .field("page", result.page())
            .log();

        return Response.ok(response).build();
    }

    /**
     * GET /api/v1/diagnostics/{id}
     * Retrieves full diagnostic details by diagnostic ID.
     */
    @GET
    @Path(ApiConstants.Paths.Diagnostics.BY_ID)
    public Response getDiagnostic(
            @PathParam(ApiConstants.Paths.Diagnostics.PATH_PARAM) String diagnosticId) {

        log.info("GET /api/v1/diagnostics/{id}")
            .field("diagnosticId", diagnosticId)
            .log();

        Optional<Diagnostic> found = diagnosticService.getDiagnosticById(diagnosticId);

        if (found.isEmpty()) {
            log.warn("Diagnostic not found")
                .field("diagnosticId", diagnosticId)
                .log();
            return Response.status(Response.Status.NOT_FOUND)
                .entity(ErrorResponse.of(404, "Not Found", "No diagnostic found with id: " + diagnosticId))
                .build();
        }

        Diagnostic diagnostic = found.get();
        Alert alert = alertRepository.findById(diagnostic.getAlertId()).orElse(null);

        log.info("Diagnostic found")
            .field("diagnosticId", diagnosticId)
            .log();

        // Ticket tracker is empty until a ticketing integration exists
        return Response.ok(DiagnosticDetailResponse.from(diagnostic, alert, clusterName)).build();
    }
}
