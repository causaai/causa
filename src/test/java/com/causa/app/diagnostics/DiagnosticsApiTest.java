package com.causa.app.diagnostics;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import com.causa.app.common.constants.AlertConstants.AlertSeverity;
import com.causa.app.common.constants.AlertConstants.AlertStatus;
import com.causa.app.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.app.core.domain.Alert;
import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.RootCauseAnalysis;
import com.causa.app.infrastructure.persistence.repositories.InMemoryAlertRepository;
import com.causa.app.infrastructure.persistence.repositories.InMemoryDiagnosticRepository;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * End-to-end API tests for the Diagnostics endpoints against a running Quarkus test application.
 */
@QuarkusTest
class DiagnosticsApiTest {

    private static final String BASE = "/api/v1/diagnostics";

    @Inject
    InMemoryDiagnosticRepository diagnosticRepository;

    @Inject
    InMemoryAlertRepository alertRepository;

    @BeforeEach
    void clean() {
        diagnosticRepository.deleteAll();
        alertRepository.deleteAll();
    }

    private Alert seedAlert(String id, String alertName, String workload, String namespace, AlertSeverity severity) {
        Alert alert = Alert.builder()
                .alertId(id)
                .alertName(alertName)
                .alertTimestamp(Instant.parse("2026-08-05T12:53:26.048Z"))
                .severity(severity)
                .status(AlertStatus.PROCESSED)
                .workloadInfo(Alert.WorkloadInfo.of("pod-" + workload, workload, namespace, "cluster-1", "Deployment"))
                .workloadName(workload)
                .build();
        return alertRepository.save(alert);
    }

    private Diagnostic seedDiagnostic(String id, String alertId, DiagnosticStatus status, RootCauseAnalysis rca, String allEvidence) {
        Diagnostic d = Diagnostic.builder()
                .diagnosticId(id)
                .alertId(alertId)
                .status(status)
                .generatedAt(Instant.parse("2026-08-05T12:56:01.073Z"))
                .rca(rca)
                .allEvidence(allEvidence)
                .build();
        return diagnosticRepository.save(d);
    }

    @Test
    @DisplayName("List is empty at start")
    void listIsEmptyAtStart() {
        given()
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(0))
                .body("page", equalTo(1))
                .body("pageSize", equalTo(20))
                .body("total", equalTo(0))
                .body("totalPages", equalTo(0));
    }

    @Test
    @DisplayName("List returns seeded diagnostics newest first with mapped alert fields")
    void listReturnsSeededDiagnosticsNewestFirst() {
        seedAlert("alrt_1", "high-memory", "auth-cache-1", "openshift-tuning", AlertSeverity.CRITICAL);
        seedAlert("alrt_2", "cpu-throttled", "payment-svc", "default", AlertSeverity.WARNING);

        seedDiagnostic("diag_1", "alrt_1", DiagnosticStatus.COMPLETED,
                new RootCauseAnalysis("auth-cache issue", "Summary of auth-cache", null, null, null, null, null, null, null, null, null), null);
        seedDiagnostic("diag_2", "alrt_2", DiagnosticStatus.IN_PROGRESS,
                new RootCauseAnalysis("payment issue", "Summary of payment", null, null, null, null, null, null, null, null, null), null);

        given()
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(2))
                .body("total", equalTo(2))
                .body("totalPages", equalTo(1))
                .body("items[0].id", equalTo("diag_2"))
                .body("items[0].status", equalTo("IN_PROGRESS"))
                .body("items[0].issue", equalTo("payment issue"))
                .body("items[0].issue_summary", equalTo("Summary of payment"))
                .body("items[0].workload_name", equalTo("payment-svc"))
                .body("items[0].namespace", equalTo("default"))
                .body("items[0].severity", equalTo("warning"))
                .body("items[0].cluster_name", equalTo("default"))
                .body("items[0].date", equalTo("2026-08-05T12:56:01.073Z"))
                .body("items[1].id", equalTo("diag_1"))
                .body("items[1].status", equalTo("COMPLETED"))
                .body("items[1].workload_name", equalTo("auth-cache-1"))
                .body("items[1].severity", equalTo("critical"));
    }

    @Test
    @DisplayName("Diagnostic whose alert is missing is listed with null alert fields and no failure")
    void diagnosticWithMissingAlertIsListedGracefully() {
        seedDiagnostic("diag_orphan", "alrt_missing", DiagnosticStatus.FAILED, null, null);

        given()
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(1))
                .body("items[0].id", equalTo("diag_orphan"))
                .body("items[0].status", equalTo("FAILED"))
                .body("items[0].issue", nullValue())
                .body("items[0].workload_name", nullValue())
                .body("items[0].namespace", nullValue())
                .body("items[0].severity", nullValue())
                .body("items[0].cluster_name", equalTo("default"));
    }

    @Test
    @DisplayName("Filtering by workload_name, namespace, combined, and matching nothing")
    void listFiltering() {
        seedAlert("alrt_1", "alert-1", "auth-cache", "prod", AlertSeverity.CRITICAL);
        seedAlert("alrt_2", "alert-2", "auth-cache", "staging", AlertSeverity.WARNING);
        seedAlert("alrt_3", "alert-3", "order-svc", "prod", AlertSeverity.INFO);

        seedDiagnostic("d1", "alrt_1", DiagnosticStatus.COMPLETED, null, null);
        seedDiagnostic("d2", "alrt_2", DiagnosticStatus.COMPLETED, null, null);
        seedDiagnostic("d3", "alrt_3", DiagnosticStatus.COMPLETED, null, null);

        // Filter by workload_name alone
        given().queryParam("workload_name", "auth-cache")
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(2))
                .body("total", equalTo(2))
                .body("items.id", contains("d2", "d1"));

        // Filter by namespace alone
        given().queryParam("namespace", "prod")
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(2))
                .body("total", equalTo(2))
                .body("items.id", contains("d3", "d1"));

        // Filter by workload_name and namespace combined
        given().queryParam("workload_name", "auth-cache")
                .queryParam("namespace", "prod")
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(1))
                .body("total", equalTo(1))
                .body("items[0].id", equalTo("d1"));

        // Filter matching nothing
        given().queryParam("workload_name", "nonexistent")
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(0))
                .body("total", equalTo(0));
    }

    @Test
    @DisplayName("Paging parameters page and page_size")
    void listPagination() {
        for (int i = 1; i <= 5; i++) {
            seedAlert("alrt_" + i, "alert-" + i, "workload-" + i, "ns", AlertSeverity.INFO);
            seedDiagnostic("diag_" + i, "alrt_" + i, DiagnosticStatus.COMPLETED, null, null);
        }

        given().queryParam("page", 1).queryParam("page_size", 2)
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(2))
                .body("page", equalTo(1))
                .body("pageSize", equalTo(2))
                .body("total", equalTo(5))
                .body("totalPages", equalTo(3))
                .body("items[0].id", equalTo("diag_5"))
                .body("items[1].id", equalTo("diag_4"));

        given().queryParam("page", 3).queryParam("page_size", 2)
                .when().get(BASE)
                .then().statusCode(200)
                .body("items", hasSize(1))
                .body("page", equalTo(3))
                .body("items[0].id", equalTo("diag_1"));
    }

    @Test
    @DisplayName("page_size = 101 returns 400 Bad Request with exact error body")
    void pageSizeExceedingMaxReturns400() {
        given().queryParam("page_size", 101)
                .when().get(BASE)
                .then().statusCode(400)
                .body("status", equalTo(400))
                .body("error", equalTo("Bad Request"))
                .body("message", equalTo("page_size must be between 1 and 100"))
                .body("timestamp", notNullValue());
    }

    @Test
    @DisplayName("page_size = 0 falls back to 20")
    void pageSizeZeroFallsBackTo20() {
        seedAlert("alrt_1", "alert-1", "w1", "ns", AlertSeverity.INFO);
        seedDiagnostic("diag_1", "alrt_1", DiagnosticStatus.COMPLETED, null, null);

        given().queryParam("page_size", 0)
                .when().get(BASE)
                .then().statusCode(200)
                .body("pageSize", equalTo(20))
                .body("items", hasSize(1));
    }

    @Test
    @DisplayName("Detail returns 200 with alert, RCA, recommendations, and rendered validation evidence")
    void detailReturns200WithFullData() {
        seedAlert("alrt_waWEGwPtpXPpeEvr", "chaos-lab-high-memory", "auth-cache-1", "openshift-tuning", AlertSeverity.CRITICAL);

        RootCauseAnalysis rca = new RootCauseAnalysis(
                "auth-cache pod in Unknown state with no resource limits",
                "The auth-cache pod is in an Unknown state ...",
                "Detailed description",
                "Technical description",
                RootCauseAnalysis.AnomalyType.POSSIBLE_GC_PAUSE,
                "Garbage collection pause",
                List.of("Log entry 1"),
                List.of("LLM evidence 1"),
                List.of(new RootCauseAnalysis.Recommendation(
                        "Immediate Mitigation",
                        "Increase memory limit",
                        "Increase memory limit description",
                        "kubectl patch implementation notes",
                        0.9,
                        List.of("alert-solution-1")
                )),
                new RootCauseAnalysis.ConfidenceSummary(0.85, "High confidence based on evidence"),
                "LLM notes text"
        );

        String evidenceJson = """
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

        seedDiagnostic("diag_iYRpHr6rt8kkXgBu", "alrt_waWEGwPtpXPpeEvr", DiagnosticStatus.COMPLETED, rca, evidenceJson);

        given()
                .when().get(BASE + "/diag_iYRpHr6rt8kkXgBu")
                .then().statusCode(200)
                .body("id", equalTo("diag_iYRpHr6rt8kkXgBu"))
                .body("status", equalTo("COMPLETED"))
                .body("alert_id", equalTo("alrt_waWEGwPtpXPpeEvr"))
                .body("alert_name", equalTo("chaos-lab-high-memory"))
                .body("severity", equalTo("critical"))
                .body("alert_received_at", equalTo("2026-08-05T12:53:26.048Z"))
                .body("workload_info.pod_name", equalTo("pod-auth-cache-1"))
                .body("workload_info.workload_name", equalTo("auth-cache-1"))
                .body("workload_info.namespace", equalTo("openshift-tuning"))
                .body("workload_info.cluster_name", equalTo("default"))
                .body("diagnosis.issue_title", equalTo("auth-cache pod in Unknown state with no resource limits"))
                .body("diagnosis.anomaly_type", equalTo("POSSIBLE_GC_PAUSE"))
                .body("diagnosis.rca_confidence_score", equalTo(0.85f))
                .body("diagnosis.confidence_summary", equalTo("High confidence based on evidence"))
                .body("diagnosis.recommendations", hasSize(1))
                .body("diagnosis.recommendations[0].solution_type", equalTo("Immediate Mitigation"))
                .body("diagnosis.recommendations[0].solution_title", equalTo("Increase memory limit"))
                .body("diagnosis.validation_evidences", hasSize(1))
                .body("diagnosis.validation_evidences[0].supporting_evidence", equalTo("Container terminated with exit code 137"))
                .body("diagnosis.validation_evidences[0].explanation", equalTo("Required: Exit code 137 observed"))
                .body("diagnosis.validation_evidences[0].source", equalTo("CONTAINER_STATUS"))
                .body("diagnosis.validation_evidences[0].raw_snippet", equalTo("Exit Code: 137"))
                .body("diagnosis.validation_evidences[0].evidence_strength", equalTo("DEFINITIVE"))
                .body("validation_result", nullValue());
    }

    @Test
    @DisplayName("Detail returns 200 with null workload_info and alert_name when alert is missing")
    void detailWithMissingAlertReturnsNullWorkloadInfo() {
        seedDiagnostic("diag_orphan_detail", "alrt_missing", DiagnosticStatus.COMPLETED, null, null);

        given()
                .when().get(BASE + "/diag_orphan_detail")
                .then().statusCode(200)
                .body("id", equalTo("diag_orphan_detail"))
                .body("status", equalTo("COMPLETED"))
                .body("alert_id", equalTo("alrt_missing"))
                .body("alert_name", nullValue())
                .body("severity", nullValue())
                .body("alert_received_at", nullValue())
                .body("workload_info", nullValue())
                .body("diagnosis", nullValue());
    }

    @Test
    @DisplayName("Detail returns 200 with diagnosis null when diagnostic has no RCA")
    void detailWithNoRcaReturnsNullDiagnosis() {
        seedAlert("alrt_1", "alert-1", "workload-1", "ns-1", AlertSeverity.CRITICAL);
        seedDiagnostic("diag_no_rca", "alrt_1", DiagnosticStatus.IN_PROGRESS, null, null);

        given()
                .when().get(BASE + "/diag_no_rca")
                .then().statusCode(200)
                .body("id", equalTo("diag_no_rca"))
                .body("status", equalTo("IN_PROGRESS"))
                .body("diagnosis", nullValue());
    }

    @Test
    @DisplayName("Detail unknown id returns 404 with exact error body")
    void detailUnknownIdReturns404() {
        given()
                .when().get(BASE + "/diag_unknown_123")
                .then().statusCode(404)
                .body("status", equalTo(404))
                .body("error", equalTo("Not Found"))
                .body("message", equalTo("No diagnostic found with id: diag_unknown_123"))
                .body("timestamp", notNullValue());
    }

    @Test
    @DisplayName("ticket_link and ticket_tracker are absent from list and detail responses")
    void ticketFieldsAreAbsentFromResponses() {
        seedAlert("alrt_1", "alert-1", "workload-1", "ns-1", AlertSeverity.CRITICAL);
        seedDiagnostic("diag_1", "alrt_1", DiagnosticStatus.COMPLETED, null, null);

        String listJson = given().when().get(BASE).then().statusCode(200).extract().asString();
        org.junit.jupiter.api.Assertions.assertFalse(listJson.contains("ticket_link"));
        org.junit.jupiter.api.Assertions.assertFalse(listJson.contains("ticket_tracker"));

        String detailJson = given().when().get(BASE + "/diag_1").then().statusCode(200).extract().asString();
        org.junit.jupiter.api.Assertions.assertFalse(detailJson.contains("ticket_link"));
        org.junit.jupiter.api.Assertions.assertFalse(detailJson.contains("ticket_tracker"));
    }

    @Test
    @DisplayName("Top-level keys of list response are exactly items, page, pageSize, total, totalPages")
    void listTopLevelKeysMatchContract() {
        Map<String, Object> json = given().when().get(BASE).then().statusCode(200).extract().as(Map.class);
        org.hamcrest.MatcherAssert.assertThat(
                json.keySet(),
                containsInAnyOrder("items", "page", "pageSize", "total", "totalPages")
        );
    }
}
