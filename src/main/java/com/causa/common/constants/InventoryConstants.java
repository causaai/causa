package com.causa.common.constants;

import java.time.Duration;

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
     * Datasource status values assigned during discovery.
     */
    public static final class DatasourceStatus {
        private DatasourceStatus() {}

        /** A datasource is reported as active when its resource exists in the cluster. */
        public static final String ACTIVE = "Active";
    }

    /**
     * Provider labels assigned to discovered datasources.
     */
    public static final class DatasourceProvider {
        private DatasourceProvider() {}

        public static final String PROMETHEUS_OPERATOR   = "Prometheus Operator (CRD)";
        public static final String PROMETHEUS_RULES      = "Prometheus Rules (CRD)";
        public static final String IN_CLUSTER_MONITORING = "In-Cluster Monitoring";
        public static final String OPENSHIFT_MONITORING  = "OpenShift Cluster Monitoring";
        public static final String ALERTMANAGER          = "Alertmanager Service";
        public static final String GRAFANA               = "Grafana Dashboard & Metrics";
        public static final String CAUSA_MCP_PLATFORM    = "Causa MCP Platform";
        public static final String KUBERNETES_MCP        = "Kubernetes MCP Server";
        public static final String PROMETHEUS_MCP        = "Prometheus MCP Server";
        public static final String JAFRA_ANALYZER        = "Jafra Diagnostic MCP / Controller";
        public static final String CONFIGMAP             = "Configured DataSource (ConfigMap)";
    }

    /**
     * Label that marks a ConfigMap as a Causa datasource.
     */
    public static final class DatasourceLabel {
        private DatasourceLabel() {}

        public static final String KEY   = "causa.io/datasource";
        public static final String VALUE = "true";
    }

    /**
     * Reconnect backoff of the cluster watcher.
     */
    public static final class WatcherBackoff {
        private WatcherBackoff() {}

        public static final Duration INITIAL = Duration.ofSeconds(1);
        public static final Duration MAX     = Duration.ofSeconds(60);
    }

    /**
     * Where an inventory response was read from.
     */
    public static final class Source {
        private Source() {}

        /** Read from the PostgreSQL cache; no Kubernetes calls were made. */
        public static final String CACHE = "cache";

        /** Discovered from the cluster and reconciled into the cache. */
        public static final String LIVE  = "live";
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
