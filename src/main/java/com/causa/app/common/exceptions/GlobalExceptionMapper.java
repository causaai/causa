package com.causa.app.common.exceptions;

import com.causa.app.api.dto.response.ErrorResponse;
import com.causa.app.common.logging.CausaLogger;

import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

/**
 * Turns a {@link ConfigException} into an HTTP 400 response with an {@link ErrorResponse} body.
 */
public class GlobalExceptionMapper {

    private static final CausaLogger log = CausaLogger.getLogger(GlobalExceptionMapper.class);

    @ServerExceptionMapper
    public Response handleConfigException(ConfigException exception) {
        log.warn("Config error")
            .field("errorType", exception.getErrorType())
            .field("message", exception.getMessage())
            .log();

        return Response.status(Response.Status.BAD_REQUEST)
            .entity(ErrorResponse.of(400, "Configuration Error", exception.getMessage()))
            .build();
    }

    @ServerExceptionMapper
    public Response handleInvalidPaginationException(InvalidPaginationException exception) {
        log.debug("Invalid pagination parameter")
            .field("message", exception.getMessage())
            .log();

        return Response.status(Response.Status.BAD_REQUEST)
            .entity(ErrorResponse.of(400, "Bad Request", exception.getMessage()))
            .build();
    }
}
