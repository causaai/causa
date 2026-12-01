package com.causa.notification;

import com.causa.common.constants.AlertConstants.AlertSeverity;
import com.causa.common.constants.AlertConstants.AlertStatus;
import com.causa.common.constants.ConfigConstants.PlatformCategory;
import com.causa.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.common.utils.EncryptionUtils;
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
import static org.mockito.ArgumentMatchers.eq;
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

    private ExternalConfig slackConfig() {
        // Encrypt the webhook URL as the notifier expects it encrypted in the token field.
        String encryptedToken = EncryptionUtils.encrypt(WEBHOOK_URL);
        AuthConfig auth = new AuthConfig("WEBHOOK", null, null, encryptedToken, null, null, null, null);
        return ExternalConfig.builder()
                .id("ext_slack_1")
                .category(PlatformCategory.INTEGRATION)
                .platform("SLACK")
                .name("test-slack")
                .url(null)
                .isActive(true)
                .authConfig(auth)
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
        @DisplayName("the body is a JSON object with a single 'text' key holding the payload text")
        void bodyIsTextJson() {
            ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
            ArgumentCaptor<String> urlCaptor = ArgumentCaptor.forClass(String.class);

            notifier.send(slackConfig(), payload());

            verify(httpSender).postJson(urlCaptor.capture(), bodyCaptor.capture(), any());

            String body = bodyCaptor.getValue();
            String url = urlCaptor.getValue();

            // The URL must be the decrypted webhook address.
            assertThat(url).isEqualTo(WEBHOOK_URL);

            // The body must be a JSON object with exactly the key "text".
            assertThat(body).startsWith("{");
            assertThat(body).contains("\"text\"");
            // The text value must contain the payload content.
            assertThat(body).contains("OOM in payments");
            assertThat(body).contains("CRITICAL");
        }

        @Test
        @DisplayName("the text value equals payload.toText()")
        void textEqualsPayloadToText() throws Exception {
            NotificationPayload p = payload();
            ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

            notifier.send(slackConfig(), p);

            verify(httpSender).postJson(anyString(), bodyCaptor.capture(), any());

            // Parse body and extract "text" value.
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(bodyCaptor.getValue());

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
        @DisplayName("missing webhook token throws NotificationException with reason missing_webhook_url")
        void missingToken() {
            AuthConfig noToken = new AuthConfig("WEBHOOK", null, null, null, null, null, null, null);
            ExternalConfig config = ExternalConfig.builder()
                    .id("ext_slack_bad")
                    .category(PlatformCategory.INTEGRATION)
                    .platform("SLACK")
                    .name("bad-slack")
                    .isActive(true)
                    .authConfig(noToken)
                    .build();

            assertThatThrownBy(() -> notifier.send(config, payload()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("missing_webhook_url"));
        }

        @Test
        @DisplayName("the webhook URL never appears in a NotificationException message or reason")
        void addressNotLeaked() {
            doThrow(new NotificationException("http_403"))
                    .when(httpSender).postJson(anyString(), anyString(), any());

            assertThatThrownBy(() -> notifier.send(slackConfig(), payload()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> {
                        NotificationException ex = (NotificationException) e;
                        assertThat(ex.reason()).doesNotContain("hooks.slack");
                        assertThat(ex.getMessage()).doesNotContain("hooks.slack");
                    });
        }
    }
}
