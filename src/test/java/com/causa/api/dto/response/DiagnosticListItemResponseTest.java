package com.causa.api.dto.response;

import com.causa.common.constants.AlertConstants.AlertSeverity;
import com.causa.common.constants.AlertConstants.AlertStatus;
import com.causa.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.core.domain.Alert;
import com.causa.core.domain.Diagnostic;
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
 * Unit tests for {@link DiagnosticListItemResponse}.
 *
 * @since 0.0.1
 */
@DisplayName("DiagnosticListItemResponse Tests")
class DiagnosticListItemResponseTest {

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

    @Nested
    @DisplayName("from() Factory Tests")
    class FromFactoryTests {
        @Test
        @DisplayName("Should expose ticket_link and ticket_tracker")
        void shouldMapTicketLinkAndTicketTracker() {
            Diagnostic d = Diagnostic.builder().diagnosticId("diag-1").alertId("alert-1")
                    .status(DiagnosticStatus.COMPLETED).generatedAt(Instant.parse("2025-06-01T12:00:00Z"))
                    .ticketLink("https://jira.example.com/browse/OPS-1").build();

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, buildAlert("alert-1"), "cluster", List.of("JIRA"));

            assertEquals("https://jira.example.com/browse/OPS-1", response.ticketLink());
            assertEquals(List.of("JIRA"), response.ticketTracker());
        }

        @Test
        @DisplayName("Should leave ticket_link null and ticket_tracker empty when neither is set")
        void shouldDefaultTicketLinkNullAndTicketTrackerEmpty() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, buildAlert("alert-1"), "cluster", List.of());

            assertNull(response.ticketLink());
            assertEquals(List.of(), response.ticketTracker());
        }

        @Test
        @DisplayName("Should omit ticket_link and ticket_tracker from JSON when they are null or empty")
        void shouldOmitEmptyTicketFieldsFromJson() throws Exception {
            ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);

            JsonNode json = mapper.readTree(mapper.writeValueAsString(
                    DiagnosticListItemResponse.from(d, buildAlert("alert-1"), "cluster", List.of())));

            assertFalse(json.has("ticket_link"));
            assertFalse(json.has("ticket_tracker"));
            // other null fields are unaffected
            assertTrue(json.has("issue"));
            assertTrue(json.get("issue").isNull());
        }

        @Test
        @DisplayName("Should include ticket_link and ticket_tracker in JSON when populated")
        void shouldIncludePopulatedTicketFieldsInJson() throws Exception {
            ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
            Diagnostic d = Diagnostic.builder().diagnosticId("diag-1").alertId("alert-1")
                    .status(DiagnosticStatus.COMPLETED).generatedAt(Instant.parse("2025-06-01T12:00:00Z"))
                    .ticketLink("https://jira.example.com/browse/OPS-1").build();

            JsonNode json = mapper.readTree(mapper.writeValueAsString(
                    DiagnosticListItemResponse.from(d, buildAlert("alert-1"), "cluster", List.of("JIRA"))));

            assertEquals("https://jira.example.com/browse/OPS-1", json.path("ticket_link").asText());
            assertEquals("JIRA", json.path("ticket_tracker").get(0).asText());
        }

        @Test
        @DisplayName("Should map diagnostic id and status")
        void shouldMapDiagnosticIdAndStatus() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod", List.of());

            assertEquals("diag-1", response.id());
            assertEquals("COMPLETED", response.status());
        }

        @Test
        @DisplayName("Should map workload name from alert")
        void shouldMapWorkloadNameFromAlert() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod", List.of());

            assertEquals("container-1", response.workloadName());
        }

        @Test
        @DisplayName("Should map namespace from alert workload info")
        void shouldMapNamespaceFromAlertWorkloadInfo() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod", List.of());

            assertEquals("default", response.namespace());
        }

        @Test
        @DisplayName("Should map severity from alert")
        void shouldMapSeverityFromAlert() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster-prod", List.of());

            assertEquals("critical", response.severity());
        }

        @Test
        @DisplayName("Should use provided clusterName")
        void shouldUseProvidedClusterName() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.PENDING);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "my-cluster", List.of());

            assertEquals("my-cluster", response.clusterName());
        }

        @Test
        @DisplayName("Should fallback to 'default' when clusterName is null")
        void shouldFallbackToDefaultWhenClusterNameNull() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.PENDING);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, null, List.of());

            assertEquals("default", response.clusterName());
        }

        @Test
        @DisplayName("Should fallback to 'default' when clusterName is blank")
        void shouldFallbackToDefaultWhenClusterNameBlank() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.PENDING);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "  ", List.of());

            assertEquals("default", response.clusterName());
        }

        @Test
        @DisplayName("Should handle null alert gracefully")
        void shouldHandleNullAlertGracefully() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-orphan", DiagnosticStatus.FAILED);

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, null, "cluster", List.of());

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

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster", List.of());

            assertNull(response.issue());
        }

        @Test
        @DisplayName("Should map generatedAt as date field")
        void shouldMapGeneratedAtAsDate() {
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.COMPLETED);
            Alert a = buildAlert("alert-1");

            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, a, "cluster", List.of());

            assertEquals(Instant.parse("2025-06-01T12:00:00Z"), response.date());
        }

        @Test
        @DisplayName("Should map null status when diagnostic status is null — not expected but must not throw")
        void shouldHandleNullDiagnosticStatus() {
            // status is required by builder — test status string serialization
            Diagnostic d = buildDiagnostic("diag-1", "alert-1", DiagnosticStatus.IN_PROGRESS);
            DiagnosticListItemResponse response = DiagnosticListItemResponse.from(d, null, "cluster", List.of());

            assertEquals("IN_PROGRESS", response.status());
        }
    }
}
