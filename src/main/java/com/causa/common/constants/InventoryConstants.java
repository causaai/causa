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
     * Human-readable values used in DTOs.
     */
    public static final class Display {
        private Display() {}

        /** Age shown when the creation timestamp is missing or unparseable. */
        public static final String UNKNOWN_AGE = "unknown";
    }
}
