package com.causa.app.core.domain;

import com.causa.app.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.app.common.constants.DiagnosticConstants.FaultDomain;

import java.time.Instant;
import java.util.Objects;

/**
 * Diagnostic domain model representing the result of root-cause analysis for an alert.
 */
public final class Diagnostic {

    private final String diagnosticId;
    private final String alertId;
    private final DiagnosticStatus status;
    private final Instant generatedAt;
    private final Float confidenceScore;
    private final FaultDomain faultDomain;
    private final RootCauseAnalysis rca;
    private final String validationResult;
    private final String validationData;
    private final String allEvidence;
    private final String evidence;

    private Diagnostic(Builder builder) {
        this.diagnosticId     = Objects.requireNonNull(builder.diagnosticId, "diagnosticId cannot be null");
        this.alertId          = Objects.requireNonNull(builder.alertId, "alertId cannot be null");
        this.status           = Objects.requireNonNull(builder.status, "status cannot be null");
        this.generatedAt      = Objects.requireNonNull(builder.generatedAt, "generatedAt cannot be null");
        this.confidenceScore  = builder.confidenceScore;
        this.faultDomain      = builder.faultDomain;
        this.rca              = builder.rca;
        this.validationResult = builder.validationResult;
        this.validationData   = builder.validationData;
        this.allEvidence      = builder.allEvidence;
        this.evidence         = builder.evidence;
    }

    public String getDiagnosticId()     { return diagnosticId; }
    public String getAlertId()          { return alertId; }
    public DiagnosticStatus getStatus() { return status; }
    public Instant getGeneratedAt()     { return generatedAt; }
    public Float getConfidenceScore()   { return confidenceScore; }
    public FaultDomain getFaultDomain() { return faultDomain; }
    public RootCauseAnalysis getRca()   { return rca; }
    public String getValidationResult() { return validationResult; }
    public String getValidationData()   { return validationData; }
    public String getAllEvidence()      { return allEvidence; }
    public String getEvidence()         { return evidence; }

    public static Builder builder() { return new Builder(); }

    /**
     * Optional filter criteria for diagnostic list queries.
     */
    public record Filter(
            String workload,
            String namespace
    ) {
        public static Filter empty() { return new Filter(null, null); }

        public boolean isEmpty() { return isBlank(workload) && isBlank(namespace); }

        private static boolean isBlank(String s) { return s == null || s.isBlank(); }
    }

    public static final class Builder {
        private String diagnosticId;
        private String alertId;
        private DiagnosticStatus status;
        private Instant generatedAt;
        private Float confidenceScore;
        private FaultDomain faultDomain;
        private RootCauseAnalysis rca;
        private String validationResult;
        private String validationData;
        private String allEvidence;
        private String evidence;

        private Builder() {}

        public Builder diagnosticId(String v)        { this.diagnosticId = v; return this; }
        public Builder alertId(String v)             { this.alertId = v; return this; }
        public Builder status(DiagnosticStatus v)    { this.status = v; return this; }
        public Builder generatedAt(Instant v)        { this.generatedAt = v; return this; }
        public Builder confidenceScore(Float v)      { this.confidenceScore = v; return this; }
        public Builder faultDomain(FaultDomain v)    { this.faultDomain = v; return this; }
        public Builder rca(RootCauseAnalysis v)      { this.rca = v; return this; }
        public Builder validationResult(String v)    { this.validationResult = v; return this; }
        public Builder validationData(String v)      { this.validationData = v; return this; }
        public Builder allEvidence(String v)         { this.allEvidence = v; return this; }
        public Builder evidence(String v)            { this.evidence = v; return this; }

        public Diagnostic build() { return new Diagnostic(this); }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Diagnostic that = (Diagnostic) o;
        return Objects.equals(diagnosticId, that.diagnosticId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(diagnosticId);
    }

    @Override
    public String toString() {
        return "Diagnostic{" +
            "diagnosticId='" + diagnosticId + '\'' +
            ", alertId='" + alertId + '\'' +
            ", status=" + status +
            ", generatedAt=" + generatedAt +
            ", confidenceScore=" + confidenceScore +
            ", faultDomain=" + faultDomain +
            '}';
    }
}
