package com.causa.app.common.exceptions;

import com.causa.app.api.dto.response.ErrorResponse;
import com.causa.app.common.logging.CausaLogger;

import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotAllowedException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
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

    @ServerExceptionMapper
    public Response handleNotFoundException(NotFoundException exception) {
        log.debug("Resource not found")
            .field("path", exception.getMessage())
            .log();

        return Response.status(Response.Status.NOT_FOUND)
            .entity(ErrorResponse.of(404, "Not Found",
                "The requested resource was not found"))
            .build();
    }

    @ServerExceptionMapper
    public Response handleMethodNotAllowedException(NotAllowedException exception) {
        log.debug("Method not allowed")
            .field("message", exception.getMessage())
            .log();

        return Response.status(Response.Status.METHOD_NOT_ALLOWED)
            .entity(ErrorResponse.of(405, "Method Not Allowed",
                "The HTTP method is not supported for this endpoint"))
            .build();
    }

    @ServerExceptionMapper
    public Response handleBadRequestException(BadRequestException exception) {
        log.debug("Bad request")
            .field("message", exception.getMessage())
            .log();

        return Response.status(Response.Status.BAD_REQUEST)
            .entity(ErrorResponse.of(400, "Bad Request",
                exception.getMessage() != null ? exception.getMessage() : "The request was malformed or invalid"))
            .build();
    }

    @ServerExceptionMapper
    public Response handleWebApplicationException(WebApplicationException exception) {
        int status = exception.getResponse().getStatus();

        if (status >= 500) {
            log.warn("Web application exception")
                .field("status", status)
                .field("message", exception.getMessage())
                .exception(exception)
                .log();
        } else {
            log.debug("Web application exception")
                .field("status", status)
                .field("message", exception.getMessage())
                .log();
        }

        String message = exception.getMessage() != null ? exception.getMessage() : "An error occurred";
        String title = Response.Status.fromStatusCode(status) != null
            ? Response.Status.fromStatusCode(status).getReasonPhrase()
            : "Error";

        return Response.status(status)
            .entity(ErrorResponse.of(status, title, message))
            .build();
    }

    @ServerExceptionMapper
    public Response handleException(Exception exception) {
        log.error("An unexpected error occurred while processing your request")
            .field("exceptionType", exception.getClass().getSimpleName())
            .field("message", exception.getMessage())
            .exception(exception)
            .log();

        return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
            .entity(ErrorResponse.of(500, "Internal Server Error",
                "An unexpected error occurred while processing your request"))
            .build();
    }
}
