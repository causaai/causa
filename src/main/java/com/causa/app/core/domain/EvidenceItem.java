package com.causa.app.core.domain;

import java.time.Instant;
import java.util.Map;

/**
 * Internal evidence model storing all metadata about evidence collected during validation.
 */
public record EvidenceItem(
    String id,
    String source,
    EvidenceType type,
    EvidenceStrength strength,
    EvidenceHypothesisAlignment evidenceHypothesisAlignment,
    String rawSnippet,
    String statement,
    String explanation,
    double confidence,
    int priority,
    Instant collectedAt,
    Map<String, String> metadata
) {

    /**
     * Type of evidence data.
     */
    public enum EvidenceType {
        KUBERNETES_EVENT,
        CONTAINER_STATUS,
        POD_STATUS,
        METRIC,
        TIME_SERIES,
        LOG_PATTERN,
        LOG_ENTRY,
        JVM_ANALYSIS,
        GC_ANALYSIS,
        MEMORY_ANALYSIS,
        THREAD_ANALYSIS,
        HEAP_DUMP_ANALYSIS,
        RECOMMENDATION,
        OPTIMIZATION_SUGGESTION,
        OTHER
    }

    /**
     * Strength of evidence.
     */
    public enum EvidenceStrength {
        DEFINITIVE,
        STRONG,
        MODERATE,
        WEAK,
        CIRCUMSTANTIAL
    }

    /**
     * Evidence hypothesis alignment indicating whether it supports or refutes the hypothesis.
     */
    public enum EvidenceHypothesisAlignment {
        SUPPORTS,
        REFUTES,
        NEUTRAL,
        CONFLICTS
    }
}
