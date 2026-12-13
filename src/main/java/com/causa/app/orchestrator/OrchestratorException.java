package com.causa.app.orchestrator;

/**
 * Failure inside the orchestrator. A retryable failure (worker error, timeout) may be attempted again by the
 * engine; a fatal one (guardrail rejection, bad workflow) never is.
 */
public class OrchestratorException extends RuntimeException {

    private final boolean retryable;

    public OrchestratorException(String message) {
        this(message, true, null);
    }

    public OrchestratorException(String message, Throwable cause) {
        this(message, true, cause);
    }

    private OrchestratorException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    /** A failure that retrying cannot fix. */
    public static OrchestratorException fatal(String message) {
        return new OrchestratorException(message, false, null);
    }

    public boolean retryable() {
        return retryable;
    }
}
