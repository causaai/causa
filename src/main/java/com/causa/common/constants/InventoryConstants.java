package com.causa.common.constants;

/**
 * Inventory Constants
 *
 * <p>Constants for the cluster inventory feature (namespace / workload / datasource discovery).
 *
 * @since 0.0.8
 */
public final class InventoryConstants {

    private InventoryConstants() {
        // Prevent instantiation
    }

    /**
     * Namespace categories assigned during discovery.
     */
    public static final class NamespaceCategory {
        private NamespaceCategory() {}

        public static final String APPLICATION         = "Application";
        public static final String OBSERVABILITY       = "Observability";
        public static final String CAUSA_CONTROL_PLANE = "Causa Control Plane";
        public static final String OPENSHIFT_SYSTEM    = "OpenShift System";
        public static final String SYSTEM              = "System";
    }

    /**
     * Namespace lifecycle phases.
     */
    public static final class NamespacePhase {
        private NamespacePhase() {}

        /** Assumed when the cluster reports no phase. */
        public static final String ACTIVE = "Active";
    }

    /**
     * Workload status values derived during discovery. A pod's own status is its phase, passed
     * through unchanged ({@code Pending}, {@code Running}, {@code Succeeded}, {@code Failed}).
     */
    public static final class WorkloadStatus {
        private WorkloadStatus() {}

        public static final String HEALTHY   = "Healthy";
        public static final String DEGRADED  = "Degraded";
        public static final String SCALING   = "Scaling";
        public static final String COMPLETED = "Completed";
        public static final String RUNNING   = "Running";
        public static final String ACTIVE    = "Active";
        public static final String SUSPENDED = "Suspended";

        /** Pod phase assumed when the cluster reports none. */
        public static final String UNKNOWN   = "Unknown";
    }

    /**
     * Human-readable values used in DTOs.
     */
    public static final class Display {
        private Display() {}

        /** Age shown when the creation timestamp is missing or unparseable. */
        public static final String UNKNOWN_AGE = "unknown";
    }
}
