package com.causa.app.common.constants;

/**
 * Constants and enums for alert processing, severity levels, and alert lifecycle status.
 */
public final class AlertConstants {

    private AlertConstants() {
        throw new AssertionError("Utility class cannot be instantiated");
    }

    /**
     * Severity levels for incoming alerts.
     */
    public enum AlertSeverity {

        CRITICAL("critical"),
        WARNING("warning"),
        INFO("info");

        private final String value;

        AlertSeverity(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        public static AlertSeverity fromString(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Alert severity value cannot be null or blank");
            }

            String normalized = value.trim().toLowerCase();

            for (AlertSeverity severity : AlertSeverity.values()) {
                if (severity.value.equals(normalized)) {
                    return severity;
                }
            }

            throw new IllegalArgumentException("Unknown alert severity: " + value);
        }

        public boolean isAtLeast(AlertSeverity minimum) {
            return this.ordinal() <= minimum.ordinal();
        }
    }

    /**
     * Alert processing status representing the Causa alert lifecycle.
     */
    public enum AlertStatus {

        ACCEPTED("ACCEPTED"),
        REJECTED("REJECTED"),
        PROCESSING("PROCESSING"),
        PROCESSED("PROCESSED");

        private final String value;

        AlertStatus(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        public static AlertStatus fromString(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Alert status value cannot be null or blank");
            }

            String normalized = value.trim().toUpperCase();

            for (AlertStatus status : AlertStatus.values()) {
                if (status.value.equals(normalized)) {
                    return status;
                }
            }

            throw new IllegalArgumentException("Unknown alert status: " + value);
        }
    }
}
