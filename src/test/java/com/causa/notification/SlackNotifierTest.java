package com.causa.notification;

import com.causa.common.constants.AlertConstants.AlertSeverity;
import com.causa.common.constants.AlertConstants.AlertStatus;
import com.causa.common.constants.ConfigConstants.PlatformCategory;
import com.causa.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.core.domain.Alert;
import com.causa.core.domain.AuthConfig;
import com.causa.core.domain.Diagnostic;
import com.causa.core.domain.ExternalConfig;
import com.causa.core.domain.RootCauseAnalysis;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("SlackNotifier")
class SlackNotifierTest {

    @Mock
    private HttpSender httpSender;

    private SlackNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new SlackNotifier(httpSender);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static final String WEBHOOK_URL = "https://hooks.slack.example.test/T000/B000/xyz";
    /** Minimal no-op AuthConfig — required by the builder but not used by SlackNotifier. */
    private static final AuthConfig NO_AUTH = new AuthConfig("WEBHOOK", null, null, null, null, null, null, null);

    private ExternalConfig slackConfig() {
        // Webhook URL lives in config.url — no encryption, no bot token involved.
        return ExternalConfig.builder()
                .id("ext_slack_1")
                .category(PlatformCategory.INTEGRATION)
                .platform("SLACK")
                .name("test-slack")
                .url(WEBHOOK_URL)
                .isActive(true)
                .authConfig(NO_AUTH)
                .build();
    }

    private NotificationPayload payload() {
        Alert alert = Alert.builder()
                .alertId("alert-1")
                .alertName("HighMemory")
                .alertTimestamp(Instant.parse("2026-01-01T00:00:00Z"))
                .severity(AlertSeverity.CRITICAL)
                .status(AlertStatus.PROCESSING)
                .workloadInfo(Alert.WorkloadInfo.of("payments-7d9f", "app", "shop", "cluster-1", "Deployment"))
                .workloadName("payments")
                .build();

        RootCauseAnalysis rca = new RootCauseAnalysis(
                "OOM in payments", "Memory limit too low", "desc", "tech desc",
                RootCauseAnalysis.AnomalyType.OOM_KILLED, "root cause",
                List.of("log1"), List.of("evidence1"), List.of(),
                new RootCauseAnalysis.ConfidenceSummary(0.8, "ok"), "notes");

        Diagnostic saved = Diagnostic.builder()
                .diagnosticId("diag_abc")
                .alertId("alert-1")
                .status(DiagnosticStatus.COMPLETED)
                .generatedAt(Instant.parse("2026-01-01T00:01:00Z"))
                .validationResult("SUPPORTED")
                .build();

        return NotificationPayload.of(alert, rca, saved, "https://ui.example.test/active-issues/diag_abc");
    }

    // -------------------------------------------------------------------------
    // Platform
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("platform() returns SLACK")
    void platform() {
        assertThat(notifier.platform()).isEqualTo("SLACK");
    }

    // -------------------------------------------------------------------------
    // Body shape
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("body sent to HttpSender")
    class Body {

        @Test
        @DisplayName("the body is a JSON object with exactly one key 'text' holding the payload text")
        void bodyIsTextJson() throws Exception {
            ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
            ArgumentCaptor<String> urlCaptor = ArgumentCaptor.forClass(String.class);

            notifier.send(slackConfig(), payload());

            verify(httpSender).postJson(urlCaptor.capture(), bodyCaptor.capture(), any());

            assertThat(urlCaptor.getValue()).isEqualTo(WEBHOOK_URL);

            // Parse the body and assert it has exactly one key: "text".
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(bodyCaptor.getValue());

            assertThat(node.isObject()).isTrue();
            assertThat(node.size()).isEqualTo(1);
            assertThat(node.has("text")).isTrue();
            // The text value must contain the payload content.
            assertThat(node.get("text").asText()).contains("OOM in payments");
            assertThat(node.get("text").asText()).contains("CRITICAL");
        }

        @Test
        @DisplayName("the text value equals payload.toText()")
        void textEqualsPayloadToText() throws Exception {
            NotificationPayload p = payload();
            ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

            notifier.send(slackConfig(), p);

            verify(httpSender).postJson(anyString(), bodyCaptor.capture(), any());

            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(bodyCaptor.getValue());

            // Exactly one key and its value equals payload.toText().
            assertThat(node.size()).isEqualTo(1);
            assertThat(node.get("text").asText()).isEqualTo(p.toText());
        }

        @Test
        @DisplayName("no additional headers are sent (Slack does not need them)")
        void noExtraHeaders() {
            ArgumentCaptor<Map> headersCaptor = ArgumentCaptor.forClass(Map.class);

            notifier.send(slackConfig(), payload());

            verify(httpSender).postJson(anyString(), anyString(), headersCaptor.capture());
            assertThat(headersCaptor.getValue()).isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Failure propagation
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("send failure")
    class Failure {

        @Test
        @DisplayName("a NotificationException from the sender is passed up unchanged")
        void senderFailurePropagated() {
            NotificationException cause = new NotificationException("http_500");
            doThrow(cause).when(httpSender).postJson(anyString(), anyString(), any());

            assertThatThrownBy(() -> notifier.send(slackConfig(), payload()))
                    .isSameAs(cause);
        }

        @Test
        @DisplayName("the reason code from the sender is preserved")
        void reasonCodePreserved() {
            doThrow(new NotificationException("timeout"))
                    .when(httpSender).postJson(anyString(), anyString(), any());

            assertThatThrownBy(() -> notifier.send(slackConfig(), payload()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("timeout"));
        }

        @Test
        @DisplayName("missing webhook URL throws NotificationException with reason missing_webhook_url")
        void missingUrl() {
            ExternalConfig config = ExternalConfig.builder()
                    .id("ext_slack_bad")
                    .category(PlatformCategory.INTEGRATION)
                    .platform("SLACK")
                    .name("bad-slack")
                    .url(null)
                    .isActive(true)
                    .authConfig(NO_AUTH)
                    .build();

            assertThatThrownBy(() -> notifier.send(config, payload()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("missing_webhook_url"));
        }

        @Test
        @DisplayName("the webhook URL never appears anywhere in the exception cause chain")
        void addressNotLeaked() {
            // The sender throws an exception with a nested cause. Neither SlackNotifier's own
            // reason/message nor any level it adds to the chain may contain the webhook URL.
            // The cause chain here is entirely produced by the mock sender — SlackNotifier must
            // propagate it as-is without wrapping or injecting the URL.
            RuntimeException nestedCause = new RuntimeException("send failed");
            doThrow(new NotificationException("http_403", nestedCause))
                    .when(httpSender).postJson(anyString(), anyString(), any());

            assertThatThrownBy(() -> notifier.send(slackConfig(), payload()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> {
                        // Walk the full cause chain and assert the URL is absent everywhere.
                        Throwable t = e;
                        while (t != null) {
                            if (t.getMessage() != null) {
                                assertThat(t.getMessage())
                                        .as("cause chain must not contain the webhook URL")
                                        .doesNotContain(WEBHOOK_URL);
                            }
                            t = t.getCause();
                        }
                        assertThat(((NotificationException) e).reason()).doesNotContain("hooks.slack");
                    });
        }
    }
}
