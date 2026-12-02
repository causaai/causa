package com.causa.api.dto.response;

import com.causa.common.constants.AlertConstants.AlertSeverity;
import com.causa.common.constants.AlertConstants.AlertStatus;
import com.causa.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.core.domain.Alert;
import com.causa.core.domain.Diagnostic;
import com.causa.core.domain.RootCauseAnalysis;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link DiagnosticDetailResponse}.
 *
 * @since 0.0.1
 */
@DisplayName("DiagnosticDetailResponse Tests")
class DiagnosticDetailResponseTest {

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
                .alertName("HighMemory")
                .alertTimestamp(Instant.parse("2025-06-01T11:55:00Z"))
                .severity(AlertSeverity.CRITICAL)
                .status(AlertStatus.PROCESSED)
                .workloadInfo(Alert.WorkloadInfo.of("pod-x", "container-x", "staging", "cluster-x", "StatefulSet"))
                .workloadName("container-x")
                .build();
    }

    @Nested
    @DisplayName("from() Factory Tests")
    class FromFactoryTests {
        @Test
        @DisplayName("Should expose ticket_link and ticket_tracker")
        void shouldMapTicketLinkAndTicketTracker() {
            Diagnostic d = Diagnostic.builder().diagnosticId("diag-1").alertId("alert-1")
                    .status(DiagnosticStatus.COMPLETED).generatedAt(Instant.parse("2025-06-01T12:00:00Z"))
                    .ticketLink("https://jira.example.com/browse/OPS-1").build();

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, buildAlert("alert-1"), "cluster", List.of("JIRA"));

            assertEquals("https://jira.example.com/browse/OPS-1", response.ticketLink());
            assertEquals(List.of("JIRA"), response.ticketTracker());
        }

        @Test
        @DisplayName("Should leave ticket_link null and ticket_tracker empty when neither is set")
        void shouldDefaultTicketLinkNullAndTicketTrackerEmpty() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, buildAlert("alert-1"), "cluster", List.of());

            assertNull(response.ticketLink());
            assertEquals(List.of(), response.ticketTracker());
        }

        @Test
        @DisplayName("Should omit ticket_link and ticket_tracker from JSON when they are null or empty")
        void shouldOmitEmptyTicketFieldsFromJson() throws Exception {
            ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);

            JsonNode json = mapper.readTree(mapper.writeValueAsString(
                    DiagnosticDetailResponse.from(d, buildAlert("alert-1"), "cluster", List.of())));

            assertFalse(json.has("ticket_link"));
            assertFalse(json.has("ticket_tracker"));
            // other null fields are unaffected
            assertTrue(json.has("diagnosis"));
            assertTrue(json.get("diagnosis").isNull());
            assertTrue(json.has("validation_result"));
            assertTrue(json.get("validation_result").isNull());
        }

        @Test
        @DisplayName("Should include ticket_link and ticket_tracker in JSON when populated")
        void shouldIncludePopulatedTicketFieldsInJson() throws Exception {
            ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
            Diagnostic d = Diagnostic.builder().diagnosticId("diag-1").alertId("alert-1")
                    .status(DiagnosticStatus.COMPLETED).generatedAt(Instant.parse("2025-06-01T12:00:00Z"))
                    .ticketLink("https://jira.example.com/browse/OPS-1").build();

            JsonNode json = mapper.readTree(mapper.writeValueAsString(
                    DiagnosticDetailResponse.from(d, buildAlert("alert-1"), "cluster", List.of("JIRA"))));

            assertEquals("https://jira.example.com/browse/OPS-1", json.path("ticket_link").asText());
            assertEquals("JIRA", json.path("ticket_tracker").get(0).asText());
        }


        @Test
        @DisplayName("Should map diagnostic id and status")
        void shouldMapDiagnosticIdAndStatus() {
            Diagnostic d = buildDiagnostic("diag-abc", "alert-abc", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-abc");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "my-cluster", List.of());

            assertEquals("diag-abc", response.id());
            assertEquals("COMPLETED", response.status());
        }

        @Test
        @DisplayName("Should map alertId from diagnostic")
        void shouldMapAlertId() {
            Diagnostic d = buildDiagnostic("diag-abc", "alert-abc", DiagnosticStatus.COMPLETED);
            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster", List.of());

            assertEquals("alert-abc", response.alertId());
        }

        @Test
        @DisplayName("Should map alert name from alert")
        void shouldMapAlertName() {
            Diagnostic d = buildDiagnostic("diag-abc", "alert-abc", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-abc");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster", List.of());

            assertEquals("HighMemory", response.alertName());
        }

        @Test
        @DisplayName("Should map severity from alert")
        void shouldMapSeverityFromAlert() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster", List.of());

            assertEquals("critical", response.severity());
        }

        @Test
        @DisplayName("Should map alertReceivedAt from alert timestamp")
        void shouldMapAlertReceivedAt() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster", List.of());

            assertEquals(Instant.parse("2025-06-01T11:55:00Z"), response.alertReceivedAt());
        }

        @Test
        @DisplayName("Should map workload info from alert")
        void shouldMapWorkloadInfoFromAlert() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "my-cluster", List.of());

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

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster", List.of());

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
            Alert a = buildAlert("alert-1");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster", List.of());

            assertNull(response.diagnosis());
        }

        @Test
        @DisplayName("Should fallback to 'default' cluster name when blank")
        void shouldFallbackToDefaultClusterName() {
            Diagnostic d = buildDiagnostic("d", "a", DiagnosticStatus.PENDING);
            Alert a = buildAlert("a");

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "", List.of());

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

            Alert a = buildAlert("alert-1");
            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, a, "cluster", List.of());

            assertNotNull(response.diagnosis());
            assertEquals("CPU Resource Exhaustion", response.diagnosis().issueTitle());
            assertEquals("Container is consistently CPU throttled", response.diagnosis().issueSummary());
            assertEquals("POSSIBLE_GC_PAUSE", response.diagnosis().anomalyType());
            assertEquals(0.85, response.diagnosis().rcaConfidenceScore());
            assertEquals("High confidence based on evidence", response.diagnosis().confidenceSummaryText());
            assertEquals("Additional LLM notes", response.diagnosis().llmNotes());
        }

        @Test
        @DisplayName("Should return the persisted validation score as rca_confidence_score")
        void shouldReturnValidationScoreWhenPersisted() {
            Diagnostic d = Diagnostic.builder()
                    .diagnosticId("d1")
                    .alertId("a1")
                    .status(DiagnosticStatus.COMPLETED)
                    .generatedAt(Instant.now())
                    .confidenceScore(0.62f)  // validation score, differs from the RCA's 0.95
                    .rca(rcaWithScore(0.95))
                    .build();

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster", List.of());

            assertEquals(0.62, response.diagnosis().rcaConfidenceScore());
        }

        @Test
        @DisplayName("Should fall back to the RCA-generated score when no score is persisted")
        void shouldFallBackToRcaScoreWhenNoPersistedScore() {
            Diagnostic d = Diagnostic.builder()
                    .diagnosticId("d1")
                    .alertId("a1")
                    .status(DiagnosticStatus.COMPLETED)
                    .generatedAt(Instant.now())
                    .rca(rcaWithScore(0.95))
                    .build();

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster", List.of());

            assertEquals(0.95, response.diagnosis().rcaConfidenceScore());
        }

        @Test
        @DisplayName("Should return null score when neither a persisted nor an RCA score exists")
        void shouldReturnNullScoreWhenNoneAvailable() {
            RootCauseAnalysis rca = new RootCauseAnalysis(
                    "Title", null, null, null, null, null, null, null, null, null, null);
            Diagnostic d = Diagnostic.builder()
                    .diagnosticId("d1")
                    .alertId("a1")
                    .status(DiagnosticStatus.COMPLETED)
                    .generatedAt(Instant.now())
                    .rca(rca)
                    .build();

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster", List.of());

            assertNull(response.diagnosis().rcaConfidenceScore());
        }

        @Test
        @DisplayName("Should keep the summary text from the RCA when the validation score is used")
        void shouldKeepSummaryTextWhenValidationScoreUsed() {
            Diagnostic d = Diagnostic.builder()
                    .diagnosticId("d1")
                    .alertId("a1")
                    .status(DiagnosticStatus.COMPLETED)
                    .generatedAt(Instant.now())
                    .confidenceScore(0.5f)
                    .rca(rcaWithScore(0.95))
                    .build();

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster", List.of());

            assertEquals("summary", response.diagnosis().confidenceSummaryText());
        }

        private RootCauseAnalysis rcaWithScore(double score) {
            return new RootCauseAnalysis(
                    "Title", null, null, null, null, null, null, null, null,
                    new RootCauseAnalysis.ConfidenceSummary(score, "summary"),
                    null);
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

            DiagnosticDetailResponse response = DiagnosticDetailResponse.from(d, null, "cluster", List.of());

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

        /** Rule-derived items carry no statement — no narrator wrote one — so the snippet stands in. */
        @Test
        @DisplayName("falls back to the snippet when no statement was written")
        void shouldFallBackToSnippet() {
            String stored = """
                [{"id": "pathB.heap", "rawSnippet": "heap.usage.trend: INCREASING"}]""";

            assertEquals("heap.usage.trend: INCREASING",
                    diagnosisWithEvidence(stored).validationEvidences().get(0).supportingEvidence());
        }

        /**
         * A diagnosis whose evidence cannot be read must still be readable. Null, blank and
         * malformed stored JSON all render as no evidence rather than a failed request.
         */
        @Test
        @DisplayName("renders no evidence rather than failing on unreadable JSON")
        void shouldNotFailOnUnreadableEvidence() {
            assertNull(diagnosisWithEvidence(null).validationEvidences());
            assertNull(diagnosisWithEvidence("  ").validationEvidences());
            assertNull(diagnosisWithEvidence("{not json").validationEvidences());
        }

        @Test
        @DisplayName("re-attaches unranked PATH B evidence items after ranked items and omits deduplicated rankable items")
        void shouldReattachUnrankedEvidenceAfterRanked() {
            String stored = """
                [
                  {"id": "ev-1", "statement": "Statement 1", "rawSnippet": "snippet 1"},
                  {"id": "ev-2", "statement": "Statement 2", "rawSnippet": "snippet 2"},
                  {"id": "ev-dup", "statement": "Duplicate Statement", "rawSnippet": "snippet dup"},
                  {"id": "ev-3-unranked", "rawSnippet": "snippet 3 unranked"}
                ]""";

            // ev-2 and ev-1 are ranked; ev-dup was dropped by ranker as duplicate; ev-3-unranked has no statement
            String validationData = """
                {"rankedEvidenceIds": ["ev-2", "ev-1"]}""";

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
                    .allEvidence(stored)
                    .validationData(validationData)
                    .build();

            List<DiagnosticDetailResponse.Evidence> evidences =
                DiagnosticDetailResponse.from(d, null, "cluster", List.of()).diagnosis().validationEvidences();

            assertNotNull(evidences);
            // ev-2 (ranked), ev-1 (ranked), ev-3-unranked (unranked re-attached) -> ev-dup omitted
            assertEquals(3, evidences.size());
            assertEquals("Statement 2", evidences.get(0).supportingEvidence());
            assertEquals("Statement 1", evidences.get(1).supportingEvidence());
            assertEquals("snippet 3 unranked", evidences.get(2).supportingEvidence());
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

            return DiagnosticDetailResponse.from(d, null, "cluster", List.of()).diagnosis();
        }
    }
}
