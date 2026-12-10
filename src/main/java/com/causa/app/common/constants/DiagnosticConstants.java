package com.causa.app.common.constants;

/**
 * Constants and enums for diagnostic analysis, fault domains, and diagnostic status.
 */
public final class DiagnosticConstants {

    private DiagnosticConstants() {
        throw new AssertionError("Utility class cannot be instantiated");
    }

    /**
     * Lifecycle status of a diagnostic analysis.
     */
    public enum DiagnosticStatus {

        PENDING("PENDING"),
        IN_PROGRESS("IN_PROGRESS"),
        VALIDATING("VALIDATING"),
        COMPLETED("COMPLETED"),
        FAILED("FAILED");

        private final String value;

        DiagnosticStatus(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        public static DiagnosticStatus fromString(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Diagnostic status value cannot be null or blank");
            }

            String normalized = value.trim().toUpperCase();

            for (DiagnosticStatus status : DiagnosticStatus.values()) {
                if (status.value.equals(normalized)) {
                    return status;
                }
            }

            throw new IllegalArgumentException("Unknown diagnostic status: " + value);
        }
    }

    /**
     * Specific memory-related diagnostic categories for alert classification.
     */
    public enum FaultDomain {

        OOM_KILLED("OOM_KILLED"),
        HIGH_MEMORY_PRESSURE("HIGH_MEMORY_PRESSURE"),
        POSSIBLE_OOM_KILLED("POSSIBLE_OOM_KILLED"),
        POSSIBLE_HIGH_MEMORY_PRESSURE("POSSIBLE_HIGH_MEMORY_PRESSURE"),
        POSSIBLE_GC_PAUSE("POSSIBLE_GC_PAUSE");

        private final String value;

        FaultDomain(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        public static FaultDomain fromString(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Fault domain value cannot be null or blank");
            }

            String normalized = value.trim().toUpperCase();

            for (FaultDomain domain : FaultDomain.values()) {
                if (domain.value.equals(normalized)) {
                    return domain;
                }
            }

            throw new IllegalArgumentException("Unknown fault domain: " + value);
        }
    }
}
