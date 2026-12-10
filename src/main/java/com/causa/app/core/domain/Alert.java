package com.causa.app.core.domain;

import com.causa.app.common.constants.AlertConstants.AlertSeverity;
import com.causa.app.common.constants.AlertConstants.AlertStatus;

import java.time.Instant;
import java.util.Objects;

/**
 * Alert domain model representing incoming workload alerts.
 */
public final class Alert {

    private final String alertId;
    private final String alertName;
    private final Instant alertTimestamp;
    private final AlertSeverity severity;
    private final AlertStatus status;
    private final WorkloadInfo workloadInfo;
    private final String workloadName;

    private Alert(Builder builder) {
        this.alertId        = Objects.requireNonNull(builder.alertId, "alertId cannot be null");
        this.alertName      = Objects.requireNonNull(builder.alertName, "alertName cannot be null");
        this.alertTimestamp = builder.alertTimestamp;
        this.severity       = Objects.requireNonNull(builder.severity, "severity cannot be null");
        this.status         = Objects.requireNonNull(builder.status, "status cannot be null");
        this.workloadInfo   = Objects.requireNonNull(builder.workloadInfo, "workloadInfo cannot be null");
        this.workloadName   = Objects.requireNonNull(builder.workloadName, "workloadName cannot be null");
    }

    public String getAlertId()            { return alertId; }
    public String getAlertName()          { return alertName; }
    public Instant getAlertTimestamp()    { return alertTimestamp; }
    public AlertSeverity getSeverity()    { return severity; }
    public AlertStatus getStatus()        { return status; }
    public WorkloadInfo getWorkloadInfo() { return workloadInfo; }
    public String getWorkloadName()       { return workloadName; }

    public static Builder builder() { return new Builder(); }

    public record WorkloadInfo(
        String podName,
        String containerName,
        String namespace,
        String clusterName,
        String workloadType
    ) {
        public static WorkloadInfo of(String podName, String containerName,
                                      String namespace, String clusterName,
                                      String workloadType) {
            return new WorkloadInfo(podName, containerName, namespace, clusterName, workloadType);
        }
    }

    public static final class Builder {
        private String alertId;
        private String alertName;
        private Instant alertTimestamp;
        private AlertSeverity severity;
        private AlertStatus status;
        private WorkloadInfo workloadInfo;
        private String workloadName;

        private Builder() {}

        public Builder alertId(String v)            { this.alertId = v; return this; }
        public Builder alertName(String v)          { this.alertName = v; return this; }
        public Builder alertTimestamp(Instant v)    { this.alertTimestamp = v; return this; }
        public Builder severity(AlertSeverity v)    { this.severity = v; return this; }
        public Builder status(AlertStatus v)        { this.status = v; return this; }
        public Builder workloadInfo(WorkloadInfo v) { this.workloadInfo = v; return this; }
        public Builder workloadName(String v)       { this.workloadName = v; return this; }

        public Alert build() { return new Alert(this); }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        return Objects.equals(alertId, ((Alert) o).alertId);
    }

    @Override
    public int hashCode() { return Objects.hash(alertId); }

    @Override
    public String toString() {
        return "Alert{alertId='" + alertId + "', alertName='" + alertName
            + "', severity=" + severity + ", status=" + status
            + ", workloadInfo=" + workloadInfo + ", workloadName='" + workloadName + "'}";
    }
}
