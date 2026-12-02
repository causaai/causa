package com.causa.core.domain;

import java.util.Arrays;

/**
 * Enumerations for the cluster inventory domain.
 *
 * <p>Pure domain types — no JPA or Fabric8 dependencies.
 *
 * @since 0.0.8
 */
public final class ClusterEnums {

    private ClusterEnums() {}

    /**
     * Kubernetes / OpenShift workload kinds tracked by the inventory.
     *
     * <p>Each value carries the Kubernetes {@code kind} and the API group, because a workload's
     * identity in {@code cluster_workloads} includes {@code api_group}. The core group
     * (Pods) uses the empty string, matching the {@code NOT NULL DEFAULT ''} column.
     */
    public enum WorkloadType {
        DEPLOYMENT("Deployment", "apps"),
        STATEFULSET("StatefulSet", "apps"),
        DAEMONSET("DaemonSet", "apps"),
        POD("Pod", ""),
        JOB("Job", "batch"),
        CRONJOB("CronJob", "batch"),
        DEPLOYMENTCONFIG("DeploymentConfig", "apps.openshift.io");

        private final String kind;
        private final String apiGroup;

        WorkloadType(String kind, String apiGroup) {
            this.kind = kind;
            this.apiGroup = apiGroup;
        }

        /** @return the Kubernetes kind, e.g. {@code "StatefulSet"} */
        public String getKind() {
            return kind;
        }

        /** @return the API group, or the empty string for the core group */
        public String getApiGroup() {
            return apiGroup;
        }

        /**
         * Looks up a type by its Kubernetes kind (case-insensitive).
         *
         * @param kind e.g. {@code "Deployment"} or {@code "deployment"}
         * @return the matching type
         * @throws IllegalArgumentException if {@code kind} is null, blank or unknown
         */
        public static WorkloadType fromKind(String kind) {
            String key = requireText(kind, "workload kind");
            return Arrays.stream(values())
                    .filter(t -> t.kind.equalsIgnoreCase(key))
                    .findFirst()
                    .orElseThrow(() -> unknown("workload kind", kind));
        }

        /**
         * Looks up a type by enum name or Kubernetes kind (case-insensitive). Intended for
         * user input (query parameters) and persisted values.
         *
         * @param value e.g. {@code "DEPLOYMENT"}, {@code "deployment"} or {@code "CronJob"}
         * @return the matching type
         * @throws IllegalArgumentException if {@code value} is null, blank or unknown
         */
        public static WorkloadType fromString(String value) {
            String key = requireText(value, "workload type");
            return Arrays.stream(values())
                    .filter(t -> t.name().equalsIgnoreCase(key) || t.kind.equalsIgnoreCase(key))
                    .findFirst()
                    .orElseThrow(() -> unknown("workload type", value));
        }
    }

    /**
     * Telemetry / observability datasource types discovered in the cluster.
     *
     * <p>The enum name is the persisted value of {@code cluster_datasources.type}.
     */
    public enum DatasourceType {
        PROMETHEUS("Prometheus"),
        SERVICE_MONITOR("ServiceMonitor"),
        POD_MONITOR("PodMonitor"),
        PROMETHEUS_RULE("PrometheusRule"),
        GRAFANA("Grafana"),
        GRAFANA_DATASOURCE("GrafanaDatasource"),
        ALERTMANAGER("Alertmanager"),
        OPENSHIFT_MONITORING("OpenShiftMonitoring"),
        CAUSA_MCP_SERVER("CausaMcpServer"),
        JAFRA_ANALYZER("JafraAnalyzer"),
        INSTANA("Instana"),
        CRYOSTAT("Cryostat"),
        KRUIZE("Kruize"),
        CONFIGMAP_DATASOURCE("ConfigMapDataSource"),
        SECRET_DATASOURCE("SecretDataSource"),
        CUSTOM_CRD("CustomCRD");

        private final String displayName;

        DatasourceType(String displayName) {
            this.displayName = displayName;
        }

        /** @return the human-readable name, e.g. {@code "ServiceMonitor"} */
        public String getDisplayName() {
            return displayName;
        }

        /**
         * Looks up a type by enum name or display name (case-insensitive).
         *
         * @param value e.g. {@code "PROMETHEUS_RULE"} or {@code "PrometheusRule"}
         * @return the matching type
         * @throws IllegalArgumentException if {@code value} is null, blank or unknown
         */
        public static DatasourceType fromString(String value) {
            String key = requireText(value, "datasource type");
            return Arrays.stream(values())
                    .filter(t -> t.name().equalsIgnoreCase(key) || t.displayName.equalsIgnoreCase(key))
                    .findFirst()
                    .orElseThrow(() -> unknown("datasource type", value));
        }
    }

    private static String requireText(String value, String what) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be null or blank");
        }
        return value.strip();
    }

    private static IllegalArgumentException unknown(String what, String value) {
        return new IllegalArgumentException("Unknown " + what + ": '" + value + "'");
    }
}
