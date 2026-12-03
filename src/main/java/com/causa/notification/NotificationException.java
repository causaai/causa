package com.causa.notification;

/**
 * Signals that a notification could not be sent.
 *
 * <p>Carries only a log-safe {@link #reason()} code such as {@code timeout} or {@code http_500}.
 * The exception message, the reason code and the cause never contain the platform address, API key
 * or token, so the exception is safe to log at WARN level.
 *
 * @since 0.0.8
 */
public class NotificationException extends RuntimeException {

    private final String reason;

    /**
     * Creates a new exception with the given log-safe reason code.
     *
     * @param reason a short, log-safe code that identifies why the send failed,
     *               for example {@code timeout} or {@code http_500}
     */
    public NotificationException(String reason) {
        super(reason);
        this.reason = reason;
    }

    /**
     * Creates a new exception with the given log-safe reason code and an underlying cause.
     *
     * @param reason a short, log-safe code, for example {@code timeout}
     * @param cause  the underlying exception; must not expose any sensitive value in its message
     */
    public NotificationException(String reason, Throwable cause) {
        super(reason, cause);
        this.reason = reason;
    }

    /**
     * Returns the log-safe reason code, for example {@code timeout} or {@code http_500}.
     */
    public String reason() {
        return reason;
    }
}
