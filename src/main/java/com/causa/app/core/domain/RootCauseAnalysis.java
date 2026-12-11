package com.causa.app.core.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Root Cause Analysis domain model representing the structured output of RCA diagnosis.
 */
public record RootCauseAnalysis(

    @JsonProperty("issue_title")
    String issueTitle,

    @JsonProperty("issue_summary")
    String issueSummary,

    @JsonProperty("issue_description")
    String issueDescription,

    @JsonProperty("technical_description")
    String technicalDescription,

    @JsonProperty("anomaly_type")
    AnomalyType anomalyType,

    @JsonProperty("root_cause")
    String rootCause,

    @JsonProperty("supporting_logs")
    List<String> supportingLogs,

    @JsonProperty("evidences")
    List<String> evidences,

    @JsonProperty("recommendations")
    List<Recommendation> recommendations,

    @JsonProperty("confidence_summary")
    ConfidenceSummary confidenceSummary,

    @JsonProperty("llm_notes")
    String llmNotes

) {

    /**
     * Confidence summary nested object in LLM output.
     */
    public record ConfidenceSummary(

        @JsonProperty("rca_confidence_score")
        Double rcaConfidenceScore,

        @JsonProperty("summary_text")
        String summaryText

    ) {}

    /**
     * A single recommendation from the LLM.
     */
    public record Recommendation(

        @JsonProperty("solution_type")
        String solutionType,

        @JsonProperty("solution_title")
        String solutionTitle,

        @JsonProperty("solution_description")
        String solutionDescription,

        @JsonProperty("implementation_notes")
        String implementationNotes,

        @JsonProperty("solution_confidence_score")
        Double solutionConfidenceScore,

        @JsonProperty("solution_alerts")
        List<String> solutionAlerts

    ) {}

    /**
     * Anomaly type categorisation for root cause analysis.
     */
    public enum AnomalyType {
        @JsonProperty("OOM_KILLED")          OOM_KILLED,
        @JsonProperty("POSSIBLE_OOM_KILLED") POSSIBLE_OOM_KILLED,
        @JsonProperty("POSSIBLE_GC_PAUSE")   POSSIBLE_GC_PAUSE,
        @JsonProperty("HEALTHY")             HEALTHY
    }
}
