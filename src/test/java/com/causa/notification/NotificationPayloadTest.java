package com.causa.notification;

import com.causa.common.constants.AlertConstants.AlertSeverity;
import com.causa.common.constants.AlertConstants.AlertStatus;
import com.causa.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.core.domain.Alert;
import com.causa.core.domain.Diagnostic;
import com.causa.core.domain.RootCauseAnalysis;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("NotificationPayload")
class NotificationPayloadTest {

    private static final String LINK = "https://ui.example.test/active-issues/diag_abc";

    private static Alert alert(String workload, String pod, String namespace) {
        return Alert.builder()
                .alertId("alert-1")
                .alertName("HighMemory")
                .alertTimestamp(Instant.parse("2026-01-01T00:00:00Z"))
                .severity(AlertSeverity.CRITICAL)
                .status(AlertStatus.PROCESSING)
                .workloadInfo(Alert.WorkloadInfo.of(pod, "app", namespace, "cluster-1", "Deployment"))
                .workloadName(workload)
                .build();
    }

    private static RootCauseAnalysis rca(String title, String summary) {
        return new RootCauseAnalysis(
                title, summary, "desc", "tech desc",
                RootCauseAnalysis.AnomalyType.OOM_KILLED, "root cause",
                List.of("log1"), List.of("evidence1"), List.of(),
                new RootCauseAnalysis.ConfidenceSummary(0.8, "ok"), "notes");
    }

    private static Diagnostic saved(String validationResult) {
        return Diagnostic.builder()
                .diagnosticId("diag_abc")
                .alertId("alert-1")
                .status(DiagnosticStatus.COMPLETED)
                .generatedAt(Instant.parse("2026-01-01T00:01:00Z"))
                .validationResult(validationResult)
                .build();
    }

    @Nested
    @DisplayName("of()")
    class Of {

        @Test
        @DisplayName("fills all nine fields from the alert, the analysis and the saved diagnostic")
        void fillsAllFields() {
            NotificationPayload p = NotificationPayload.of(
                    alert("payments", "payments-7d9f", "shop"), rca("OOM in payments", "Memory limit too low"),
                    saved("SUPPORTED"), LINK);

            assertThat(p.diagnosticId()).isEqualTo("diag_abc");
            assertThat(p.title()).isEqualTo("OOM in payments");
            assertThat(p.summary()).isEqualTo("Memory limit too low");
            assertThat(p.severity()).isEqualTo("CRITICAL");
            assertThat(p.workload()).isEqualTo("payments");
            assertThat(p.podName()).isEqualTo("payments-7d9f");
            assertThat(p.namespace()).isEqualTo("shop");
            assertThat(p.validationResult()).isEqualTo("SUPPORTED");
            assertThat(p.link()).isEqualTo(LINK);
        }

        @Test
        @DisplayName("cuts a long title at 200 and a long summary at 1000 characters")
        void cutsLongText() {
            NotificationPayload p = NotificationPayload.of(
                    alert("w", "p", "n"), rca("t".repeat(500), "s".repeat(5000)), saved("SUPPORTED"), LINK);

            assertThat(p.title()).hasSize(200).endsWith("...");
            assertThat(p.summary()).hasSize(1000).endsWith("...");
        }

        @Test
        @DisplayName("keeps text at exactly the limit unchanged")
        void keepsTextAtLimit() {
            NotificationPayload p = NotificationPayload.of(
                    alert("w", "p", "n"), rca("t".repeat(200), "s".repeat(1000)), saved("SUPPORTED"), LINK);

            assertThat(p.title()).isEqualTo("t".repeat(200));
            assertThat(p.summary()).isEqualTo("s".repeat(1000));
        }

        @Test
        @DisplayName("trims leading and trailing spaces")
        void trims() {
            NotificationPayload p = NotificationPayload.of(
                    alert("w", "p", "n"), rca("  title  ", "\n summary \t"), saved("SUPPORTED"), LINK);

            assertThat(p.title()).isEqualTo("title");
            assertThat(p.summary()).isEqualTo("summary");
        }

        @Test
        @DisplayName("shows null or blank values as \"-\", including pod name and namespace")
        void emptyBecomesDash() {
            NotificationPayload p = NotificationPayload.of(
                    alert("   ", null, ""), rca(null, "  "), saved(null), LINK);

            assertThat(p.title()).isEqualTo("-");
            assertThat(p.summary()).isEqualTo("-");
            assertThat(p.workload()).isEqualTo("-");
            assertThat(p.podName()).isEqualTo("-");
            assertThat(p.namespace()).isEqualTo("-");
            assertThat(p.validationResult()).isEqualTo("-");
        }

        @Test
        @DisplayName("shows \"-\" for the analysis fields when there is no analysis")
        void nullRca() {
            NotificationPayload p = NotificationPayload.of(alert("w", "p", "n"), null, saved("SUPPORTED"), LINK);

            assertThat(p.title()).isEqualTo("-");
            assertThat(p.summary()).isEqualTo("-");
        }

        @Test
        @DisplayName("leaves the link null when it is null, empty or blank")
        void noLink() {
            Alert a = alert("w", "p", "n");
            RootCauseAnalysis r = rca("t", "s");
            Diagnostic d = saved("SUPPORTED");

            assertThat(NotificationPayload.of(a, r, d, null).link()).isNull();
            assertThat(NotificationPayload.of(a, r, d, "").link()).isNull();
            assertThat(NotificationPayload.of(a, r, d, "   ").link()).isNull();
        }

        @Test
        @DisplayName("uses the given link as it is, without building or changing it")
        void usesLinkAsGiven() {
            NotificationPayload p = NotificationPayload.of(
                    alert("w", "p", "n"), rca("t", "s"), saved("SUPPORTED"), "  " + LINK + "  ");

            assertThat(p.link()).isEqualTo(LINK);
        }
    }

    @Nested
    @DisplayName("toText()")
    class ToText {

        @Test
        @DisplayName("shows every field and the link")
        void withLink() {
            String text = NotificationPayload.of(
                    alert("payments", "payments-7d9f", "shop"), rca("OOM in payments", "Memory limit too low"),
                    saved("SUPPORTED"), LINK).toText();

            assertThat(text)
                    .contains("OOM in payments")
                    .contains("Severity: CRITICAL")
                    .contains("Workload: payments")
                    .contains("Pod: payments-7d9f")
                    .contains("Namespace: shop")
                    .contains("Validation: SUPPORTED")
                    .contains("Memory limit too low")
                    .contains("Open in Causa: " + LINK);
        }

        @Test
        @DisplayName("leaves the link line out when there is no link")
        void withoutLink() {
            String text = NotificationPayload.of(
                    alert("w", "p", "n"), rca("t", "s"), saved("SUPPORTED"), null).toText();

            assertThat(text).doesNotContain("Open in Causa").doesNotContain("null");
        }
    }
}
