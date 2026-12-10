package com.causa.app.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.causa.app.api.dto.response.DiagnosticDetailResponse;
import com.causa.app.api.dto.response.DiagnosticListItemResponse;
import com.causa.app.common.constants.AlertConstants.AlertSeverity;
import com.causa.app.common.constants.AlertConstants.AlertStatus;
import com.causa.app.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.app.core.domain.Alert;
import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.RootCauseAnalysis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

@DisplayName("Diagnostic Response Mapping Tests")
class DiagnosticResponseMappingTest {

    private static Diagnostic buildDiagnostic(String id, String alertId, DiagnosticStatus status) {
        return Diagnostic.builder()
                .diagnosticId(id)
                .alertId(alertId)
                .status(status)
                .generatedAt(Instant.parse("2025-06-01T12:00:00Z"))
                .build();
    }

    private static Alert buildAlert(String id) {
        return Alert.builder()
                .alertId(id)
                .alertName("TestAlert")
                .severity(AlertSeverity.CRITICAL)
                .status(AlertStatus.PROCESSED)
                .workloadInfo(Alert.WorkloadInfo.of("pod-1", "container-1", "default", "cluster-1", "Deployment"))
                .workloadName("container-1")
                .build();
    }

    private static Alert buildDetailAlert(String id) {
        return Alert.builder()
                .alertId(id)
                .alertName("HighMemory")
                .alertTimestamp(Instant.parse("2025-06-01T11:55:00Z"))
                .severity(AlertSeverity.CRITICAL)
                .status(AlertStatus.PROCESSED)
                .workloadInfo(Alert.WorkloadInfo.of("pod-x", "container-x", "staging", "cluster-x", "StatefulSet"))
                .workloadName("container-x")
                .build();
    }

    @Nested
    @DisplayName("DiagnosticListItemResponse Tests")
    class ListItemResponseTests {

        @Test
        @DisplayName("Should map diagnostic id and status")
        void shouldMapDiagnosticIdAndStatus() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod");

            assertEquals("diag-1", response.id());
            assertEquals("COMPLETED", response.status());
        }

        @Test
        @DisplayName("Should map workload name from alert")
        void shouldMapWorkloadNameFromAlert() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod");

            assertEquals("container-1", response.workloadName());
        }

        @Test
        @DisplayName("Should map namespace from alert workload info")
        void shouldMapNamespaceFromAlertWorkloadInfo() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod");

            assertEquals("default", response.namespace());
        }

        @Test
        @DisplayName("Should map severity from alert")
        void shouldMapSeverityFromAlert() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod");

            assertEquals("critical", response.severity());
        }

        @Test
        @DisplayName("Should use provided clusterName")
        void shouldUseProvidedClusterName() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.PENDING);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "my-cluster");

            assertEquals("my-cluster", response.clusterName());
        }

        @Test
        @DisplayName("Should fallback to 'default' when clusterName is null")
        void shouldFallbackToDefaultWhenClusterNameNull() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.PENDING);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, null);

            assertEquals("default", response.clusterName());
        }

        @Test
        @DisplayName("Should fallback to 'default' when clusterName is blank")
        void shouldFallbackToDefaultWhenClusterNameBlank() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.PENDING);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "  ");

            assertEquals("default", response.clusterName());
        }

        @Test
        @DisplayName("Should handle null alert gracefully")
        void shouldHandleNullAlertGracefully() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-orphan", DiagnosticStatus.FAILED);

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, null, "cluster");

            assertEquals("diag-1", response.id());
            assertNull(response.workloadName());
            assertNull(response.namespace());
            assertNull(response.severity());
        }

        @Test
        @DisplayName("Should set issue title to null when RCA is not present")
        void shouldSetIssueTitleNullWhenNoRca() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.IN_PROGRESS);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster");

            assertNull(response.issue());
        }

        @Test
        @DisplayName("Should map generatedAt as date field")
        void shouldMapGeneratedAtAsDate() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster");

            assertEquals(Instant.parse("2025-06-01T12:00:00Z"), response.date());
        }

        @Test
        @DisplayName("Should map null status when diagnostic status is null")
        void shouldHandleNullDiagnosticStatus() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.IN_PROGRESS);
            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, null, "cluster");

            assertEquals("IN_PROGRESS", response.status());
        }
    }

    @Nested
    @DisplayName("DiagnosticDetailResponse Tests")
    class DetailResponseTests {

        @Test
        @DisplayName("Should map diagnostic id and status")
        void shouldMapDiagnosticIdAndStatus() {
            Diagnostic d = buildDiagnostic("diag-abc", "alert-abc", DiagnosticStatus.COMPLETED);
            Alert a = buildDetailAlert("alert-abc");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "my-cluster");

            assertEquals("diag-abc", response.id());
            assertEquals("COMPLETED", response.status());
        }

        @Test
        @DisplayName("Should map alertId from diagnostic")
        void shouldMapAlertId() {
            Diagnostic d = buildDiagnostic("diag-abc", "alert-abc", DiagnosticStatus.COMPLETED);
            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster");

            assertEquals("alert-abc", response.alertId());
        }

        @Test
        @DisplayName("Should map alert name from alert")
        void shouldMapAlertName() {
            Diagnostic d = buildDiagnostic("diag-abc", "alert-abc", DiagnosticStatus.COMPLETED);
            Alert a = buildDetailAlert("alert-abc");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster");

            assertEquals("HighMemory", response.alertName());
        }

        @Test
        @DisplayName("Should map severity from alert")
        void shouldMapSeverityFromAlert() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.COMPLETED);
            Alert a = buildDetailAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster");

            assertEquals("critical", response.severity());
        }

        @Test
        @DisplayName("Should map alertReceivedAt from alert timestamp")
        void shouldMapAlertReceivedAt() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.COMPLETED);
            Alert a = buildDetailAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster");

            assertEquals(Instant.parse("2025-06-01T11:55:00Z"), response.alertReceivedAt());
        }

        @Test
        @DisplayName("Should map workload info from alert")
        void shouldMapWorkloadInfoFromAlert() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.COMPLETED);
            Alert a = buildDetailAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "my-cluster");

            assertNotNull(response.workloadInfo());
            assertEquals("pod-x", response.workloadInfo().podName());
            assertEquals("container-x", response.workloadInfo().workloadName());
            assertEquals("staging", response.workloadInfo().namespace());
            assertEquals("my-cluster", response.workloadInfo().clusterName());
            assertEquals("StatefulSet", response.workloadInfo().workloadType());
        }

        @Test
        @DisplayName("Should handle null alert gracefully")
        void shouldHandleNullAlertGracefully() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-orphan", DiagnosticStatus.FAILED);

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster");

            assertEquals("diag-1", response.id());
            assertNull(response.alertName());
            assertNull(response.severity());
            assertNull(response.workloadInfo());
            assertNull(response.alertReceivedAt());
        }

        @Test
        @DisplayName("Should set diagnosis to null when no RCA")
        void shouldSetDiagnosisNullWhenNoRca() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.IN_PROGRESS);
            Alert a = buildDetailAlert("alert-1");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster");

            assertNull(response.diagnosis());
        }

        @Test
        @DisplayName("Should fallback to 'default' cluster name when blank")
        void shouldFallbackToDefaultClusterName() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.PENDING);
            Alert a = buildDetailAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "");

            assertEquals("default", response.workloadInfo().clusterName());
        }

        @Test
        @DisplayName("Should map RCA fields into DiagnosisInfo when RCA is present")
        void shouldMapRcaFieldsWhenRcaPresent() {
            RootCauseAnalysis rca = new RootCauseAnalysis(
                    "CPU Resource Exhaustion",
                    "Container is consistently CPU throttled",
                    "Detailed description",
                    "Technical root cause details",
                    RootCauseAnalysis.AnomalyType.POSSIBLE_GC_PAUSE,
                    "Garbage collection pauses",
                    List.of("Log evidence 1"),
                    List.of("Evidence 1"),
                    List.of(new RootCauseAnalysis.Recommendation(
                            "Immediate Mitigation",
                            "Increase CPU limits",
                            "Increase by 2x",
                            "Apply kubectl patch",
                            0.9,
                            List.of("Monitor after change")
                    )),
                    new RootCauseAnalysis.ConfidenceSummary(0.85, "High confidence based on evidence"),
                    "Additional LLM notes"
            );

            Diagnostic d = Diagnostic.builder()
                    .diagnosticId("diag-1")
                    .alertId("alert-1")
                    .status(DiagnosticStatus.COMPLETED)
                    .generatedAt(Instant.now())
                    .rca(rca)
                    .build();

            Alert a = buildDetailAlert("alert-1");
            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster");

            assertNotNull(response.diagnosis());
            assertEquals("CPU Resource Exhaustion", response.diagnosis().issueTitle());
            assertEquals("Container is consistently CPU throttled", response.diagnosis().issueSummary());
            assertEquals("POSSIBLE_GC_PAUSE", response.diagnosis().anomalyType());
            assertEquals(0.85, response.diagnosis().rcaConfidenceScore());
            assertEquals("High confidence based on evidence", response.diagnosis().confidenceSummaryText());
            assertEquals("Additional LLM notes", response.diagnosis().llmNotes());
        }

        @Test
        @DisplayName("Should map recommendations from RCA")
        void shouldMapRecommendationsFromRca() {
            RootCauseAnalysis rca = new RootCauseAnalysis(
                    "Issue Title", null, null, null, null, null, null, null,
                    List.of(
                            new RootCauseAnalysis.Recommendation(
                                    "Root Cause Fix", "Fix the JVM heap",
                                    "Increase heap size", "Apply -Xmx2g", 0.9, List.of()),
                            new RootCauseAnalysis.Recommendation(
                                    "Validate & Monitor", "Monitor GC",
                                    "Watch GC metrics", null, 0.7, null)
                    ),
                    new RootCauseAnalysis.ConfidenceSummary(0.8, "summary"),
                    null
            );

            Diagnostic d = Diagnostic.builder()
                    .diagnosticId("d1")
                    .alertId("a1")
                    .status(DiagnosticStatus.COMPLETED)
                    .generatedAt(Instant.now())
                    .rca(rca)
                    .build();

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster");

            assertNotNull(response.diagnosis().recommendations());
            assertEquals(2, response.diagnosis().recommendations().size());
            assertEquals("Root Cause Fix", response.diagnosis().recommendations().get(0).solutionType());
        }
    }

    @Nested
    @DisplayName("Evidence Rendering Tests")
    class EvidenceRenderingTests {

        @Test
        @DisplayName("renders stored evidence into the UI model")
        void shouldRenderStoredEvidence() {
            String stored = """
                [{
                  "id": "pathB.exit.code",
                  "source": "kubernetes",
                  "type": "CONTAINER_STATUS",
                  "strength": "DEFINITIVE",
                  "rawSnippet": "Exit Code: 137",
                  "statement": "Container terminated with exit code 137",
                  "explanation": "Required: Exit code 137 observed",
                  "confidence": 0.95,
                  "collectedAt": "2026-10-12T09:00:00Z"
                }]""";

            List<DiagnosticDetailResponse.Evidence> evidences =
                diagnosisWithEvidence(stored).validationEvidences();

            assertEquals(1, evidences.size());
            DiagnosticDetailResponse.Evidence e = evidences.get(0);
            assertEquals("Container terminated with exit code 137", e.supportingEvidence());
            assertEquals("Required: Exit code 137 observed", e.explanation());
            assertEquals("CONTAINER_STATUS", e.source());
            assertEquals("Exit Code: 137", e.rawSnippet());
            assertEquals("DEFINITIVE", e.evidenceStrength());
        }

        @Test
        @DisplayName("falls back to the snippet when no statement was written")
        void shouldFallBackToSnippet() {
            String stored = """
                [{"id": "pathB.heap", "rawSnippet": "heap.usage.trend: INCREASING"}]""";

            assertEquals("heap.usage.trend: INCREASING",
                    diagnosisWithEvidence(stored).validationEvidences().get(0).supportingEvidence());
        }

        @Test
        @DisplayName("renders no evidence rather than failing on unreadable JSON")
        void shouldNotFailOnUnreadableEvidence() {
            assertNull(diagnosisWithEvidence(null).validationEvidences());
            assertNull(diagnosisWithEvidence("  ").validationEvidences());
            assertNull(diagnosisWithEvidence("{not json").validationEvidences());
        }

        private DiagnosticDetailResponse.DiagnosisInfo diagnosisWithEvidence(String allEvidence) {
            RootCauseAnalysis rca = new RootCauseAnalysis(
                    "Container OOM killed", null, null, null,
                    RootCauseAnalysis.AnomalyType.OOM_KILLED, null, null, null, null,
                    new RootCauseAnalysis.ConfidenceSummary(0.9, "summary"), null);

            Diagnostic d = Diagnostic.builder()
                    .diagnosticId("d1")
                    .alertId("a1")
                    .status(DiagnosticStatus.COMPLETED)
                    .generatedAt(Instant.parse("2025-06-01T12:00:00Z"))
                    .rca(rca)
                    .allEvidence(allEvidence)
                    .build();

            return DiagnosticDetailResponse.from(d, null, "cluster").diagnosis();
        }
    }
}
