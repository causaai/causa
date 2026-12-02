package com.causa.common.exceptions;

/**
 * Unchecked exception for cluster inventory discovery failures.
 *
 * <p>Discovery must signal failure rather than return an empty or partial result: the reconcile step
 * cannot tell "the cluster has nothing" from "the listing failed", and treating a failure as empty
 * would purge the whole cache.
 *
 * @since 0.0.8
 */
public class ClusterDiscoveryException extends RuntimeException {

    private final String errorType;

    public ClusterDiscoveryException(String message, String errorType) {
        super(message);
        this.errorType = errorType;
    }

    public ClusterDiscoveryException(String message, String errorType, Throwable cause) {
        super(message, cause);
        this.errorType = errorType;
    }

    public ClusterDiscoveryException(String message, Throwable cause) {
        this(message, cause != null ? cause.getClass().getSimpleName() : "Unknown", cause);
    }

    public String getErrorType() {
        return errorType;
    }
}
