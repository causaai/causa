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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("NotificationPayload")
class NotificationPayloadTest {

    // Deliberately does not contain the diagnostic id, so tests can tell the id and the link apart.
    private static final String LINK = "https://ui.example.test/open/case-42";

    private static String nonRepeating(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append((char) ('a' + (i % 26)));
        }
        return sb.toString();
    }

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
                    alert("w", "p", "n"),
                    rca(nonRepeating(500), nonRepeating(5000)),
                    saved("SUPPORTED"),
                    LINK);

            assertThat(p.title()).isEqualTo(nonRepeating(197) + "...");
            assertThat(p.summary()).isEqualTo(nonRepeating(997) + "...");
        }

        @Test
        @DisplayName("truncates at Unicode code-point boundary to prevent splitting supplementary characters")
        void preventsSplitSupplementaryCharacters() {
            // MAX_TITLE (200) - ELLIPSIS (3) = 197 limit index.
            // Place 🚀 (surrogate pair) at index 196 (high surrogate) and 197 (low surrogate).
            String longTitleWithStraddlingEmoji = "a".repeat(196) + "🚀" + "b".repeat(10);
            
            // Place 🚀 completely before the 197 index (high surrogate at 195, low surrogate at 196).
            String longTitleWithSafeEmoji = "a".repeat(195) + "🚀" + "b".repeat(10);

            // MAX_SUMMARY (1000) - ELLIPSIS (3) = 997 limit index.
            // Place 🚀 at index 996 and 997.
            String longSummaryWithStraddlingEmoji = "s".repeat(996) + "🚀" + "x".repeat(10);
            
            // Place 🚀 completely before the 997 index (995 and 996).
            String longSummaryWithSafeEmoji = "s".repeat(995) + "🚀" + "x".repeat(10);

            NotificationPayload pStraddling = NotificationPayload.of(
                    alert("w", "p", "n"),
                    rca(longTitleWithStraddlingEmoji, longSummaryWithStraddlingEmoji),
                    saved("SUPPORTED"),
                    LINK);

            NotificationPayload pSafe = NotificationPayload.of(
                    alert("w", "p", "n"),
                    rca(longTitleWithSafeEmoji, longSummaryWithSafeEmoji),
                    saved("SUPPORTED"),
                    LINK);

            // Straddling surrogate pair must be truncated back by 1 char to avoid an unpaired surrogate.
            assertThat(pStraddling.title()).isEqualTo("a".repeat(196) + "...");
            assertThat(pStraddling.summary()).isEqualTo("s".repeat(996) + "...");

            // Safe surrogate pair is fully included in the truncated output.
            assertThat(pSafe.title()).isEqualTo("a".repeat(195) + "🚀...");
            assertThat(pSafe.summary()).isEqualTo("s".repeat(995) + "🚀...");
        }

        @Test
        @DisplayName("keeps text at exactly the limit unchanged")
        void keepsTextAtLimit() {
            NotificationPayload p = NotificationPayload.of(
                    alert("w", "p", "n"),
                    rca(nonRepeating(200), nonRepeating(1000)),
                    saved("SUPPORTED"),
                    LINK);

            assertThat(p.title()).isEqualTo(nonRepeating(200));
            assertThat(p.summary()).isEqualTo(nonRepeating(1000));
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
    @DisplayName("constructor")
    class Constructor {

        @Test
        @DisplayName("applies the same rules when the record is built directly")
        void cleansDirectConstruction() {
            NotificationPayload p = new NotificationPayload(
                    "  diag_abc  ", null, nonRepeating(5000), "   ", "  payments  ", "", null, "\t", "  " + LINK + "  ");

            assertThat(p.diagnosticId()).isEqualTo("diag_abc");
            assertThat(p.title()).isEqualTo("-");
            assertThat(p.summary()).isEqualTo(nonRepeating(997) + "...");
            assertThat(p.severity()).isEqualTo("-");
            assertThat(p.workload()).isEqualTo("payments");
            assertThat(p.podName()).isEqualTo("-");
            assertThat(p.namespace()).isEqualTo("-");
            assertThat(p.validationResult()).isEqualTo("-");
            assertThat(p.link()).isEqualTo(LINK);
        }

        @Test
        @DisplayName("cuts a long title at 200 characters when built directly")
        void cutsDirectTitle() {
            NotificationPayload p = new NotificationPayload(
                    "diag_abc", nonRepeating(500), "s", "CRITICAL", "w", "p", "n", "SUPPORTED", null);

            assertThat(p.title()).isEqualTo(nonRepeating(197) + "...");
        }

        @Test
        @DisplayName("leaves the link null when built directly with a null or blank link")
        void directNoLink() {
            assertThat(new NotificationPayload("diag_abc", "t", "s", "CRITICAL", "w", "p", "n", "SUPPORTED", null).link()).isNull();
            assertThat(new NotificationPayload("diag_abc", "t", "s", "CRITICAL", "w", "p", "n", "SUPPORTED", "  ").link()).isNull();
        }

        @Test
        @DisplayName("toText() never prints the word null for a payload built directly with null fields")
        void directNullsNeverPrinted() {
            String text = new NotificationPayload("diag_abc", null, null, null, null, null, null, null, null).toText();

            assertThat(text).doesNotContain("null");
        }

        @Test
        @DisplayName("cannot be built without a diagnostic id")
        void idRequired() {
            assertThatThrownBy(() -> new NotificationPayload(null, "t", "s", "CRITICAL", "w", "p", "n", "SUPPORTED", LINK))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("diagnosticId is required");
            assertThatThrownBy(() -> new NotificationPayload("", "t", "s", "CRITICAL", "w", "p", "n", "SUPPORTED", LINK))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new NotificationPayload("   ", "t", "s", "CRITICAL", "w", "p", "n", "SUPPORTED", LINK))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("the error for a missing id contains no payload text, so it is safe to log")
        void idErrorIsLogSafe() {
            assertThatThrownBy(() -> new NotificationPayload(null, "secret title", "secret summary", "CRITICAL",
                    "w", "p", "n", "SUPPORTED", "https://secret.example.test/x"))
                    .hasMessage("diagnosticId is required")
                    .hasMessageNotContaining("secret");
        }

        @Test
        @DisplayName("of() fails with the same error when the saved diagnostic has no id")
        void ofWithoutId() {
            Diagnostic noId = mock(Diagnostic.class);
            when(noId.getDiagnosticId()).thenReturn(null);

            assertThatThrownBy(() -> NotificationPayload.of(alert("w", "p", "n"), rca("t", "s"), noId, LINK))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("diagnosticId is required");
        }
    }

    @Nested
    @DisplayName("toText()")
    class ToText {

        @Test
        @DisplayName("shows every field, the analysis id and the link")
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
                    .contains("Validation Result: SUPPORTED")
                    .contains("Memory limit too low")
                    .contains("Analysis: diag_abc")
                    .contains("Open in Causa: " + LINK);
        }

        @Test
        @DisplayName("shows the analysis id even when there is no link")
        void idWithoutLink() {
            String text = NotificationPayload.of(
                    alert("w", "p", "n"), rca("t", "s"), saved("SUPPORTED"), null).toText();

            assertThat(text).contains("Analysis: diag_abc").doesNotContain("Open in Causa");
        }

        @Test
        @DisplayName("prints the trimmed id on its own line, after the summary and before the link")
        void idLineOrder() {
            String text = new NotificationPayload("  diag_abc  ", "t", "summary-text", "CRITICAL", "w", "p", "n",
                    "SUPPORTED", LINK).toText();

            assertThat(text).endsWith("summary-text\nAnalysis: diag_abc\nOpen in Causa: " + LINK);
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
