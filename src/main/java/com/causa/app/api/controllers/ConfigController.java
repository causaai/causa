package com.causa.app.api.controllers;

import com.causa.app.api.dto.request.LlmConfigRequest;
import com.causa.app.api.dto.response.LlmConfigResponse;
import com.causa.app.common.logging.CausaLogger;
import com.causa.app.core.domain.LlmConfig;
import com.causa.app.core.services.LlmConfigService;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;

/**
 * Config API controller. Only the LLM endpoints are ported from mvp_demo.
 *
 * <ul>
 *   <li>{@code GET    /api/v1/configs/llm}              — list LLM provider configs</li>
 *   <li>{@code PUT    /api/v1/configs/llm/{provider}}   — upsert LLM provider config</li>
 *   <li>{@code DELETE /api/v1/configs/llm/{provider}}   — delete LLM provider config</li>
 * </ul>
 *
 * <p>Secrets are masked in every response. Errors are thrown as
 * {@code ConfigException} and mapped to HTTP responses by {@code GlobalExceptionMapper}.
 */
@Path("/api/v1/configs")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ConfigController {

    private static final CausaLogger log = CausaLogger.getLogger(ConfigController.class);

    private final LlmConfigService llmConfigService;

    @Inject
    public ConfigController(LlmConfigService llmConfigService) {
        this.llmConfigService = llmConfigService;
    }

    /**
     * GET /api/v1/configs/llm
     * Lists all LLM provider configurations.
     */
    @GET
    @Path("/llm")
    public Response listLlm() {
        log.info("GET /api/v1/configs/llm").log();
        return Response.ok(toLlmResponses(llmConfigService.listAll())).build();
    }

    /**
     * PUT /api/v1/configs/llm/{provider}
     * Upserts an LLM provider configuration.
     */
    @PUT
    @Path("/llm/{provider}")
    public Response upsertLlm(
            @PathParam("provider") String provider,
            LlmConfigRequest request) {

        log.info("PUT /api/v1/configs/llm/{provider}")
            .field("provider", provider).log();

        LlmConfig saved = llmConfigService.upsert(provider, request);
        return Response.ok(LlmConfigResponse.from(saved)).build();
    }

    /**
     * DELETE /api/v1/configs/llm/{provider}
     * Deletes an LLM provider configuration.
     */
    @DELETE
    @Path("/llm/{provider}")
    public Response deleteLlm(@PathParam("provider") String provider) {
        log.info("DELETE /api/v1/configs/llm/{provider}")
            .field("provider", provider).log();
        llmConfigService.delete(provider);
        return Response.noContent().build();
    }

    private List<LlmConfigResponse> toLlmResponses(List<LlmConfig> configs) {
        return configs.stream().map(LlmConfigResponse::from).toList();
    }
}
