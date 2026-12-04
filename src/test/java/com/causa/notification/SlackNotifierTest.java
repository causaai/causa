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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

        private JsonNode sentBody(NotificationPayload p) throws Exception {
            ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
            notifier.send(slackConfig(), p);
            verify(httpSender).postJson(anyString(), bodyCaptor.capture(), any());
            return new ObjectMapper().readTree(bodyCaptor.getValue());
        }

        private NotificationPayload payloadWith(String title, String summary, String pod, String link) {
            return new NotificationPayload("diag_abc", title, summary, "CRITICAL", "payments", pod, "shop",
                    "SUPPORTED", link);
        }

        @Test
        @DisplayName("the body is posted to the saved webhook address")
        void postedToWebhook() {
            ArgumentCaptor<String> urlCaptor = ArgumentCaptor.forClass(String.class);

            notifier.send(slackConfig(), payload());

            verify(httpSender).postJson(urlCaptor.capture(), anyString(), any());
            assertThat(urlCaptor.getValue()).isEqualTo(WEBHOOK_URL);
        }

        @Test
        @DisplayName("the body has a plain text fallback and blocks")
        void hasFallbackTextAndBlocks() throws Exception {
            JsonNode node = sentBody(payload());

            assertThat(node.size()).isEqualTo(2);
            assertThat(node.get("text").asText()).isEqualTo("CRITICAL: OOM in payments (payments, shop)");
            assertThat(node.get("blocks").isArray()).isTrue();
        }

        @Test
        @DisplayName("blocks are header, fields, summary, link and analysis id, in that order")
        void blockOrder() throws Exception {
            JsonNode blocks = sentBody(payload()).get("blocks");

            assertThat(blocks.size()).isEqualTo(5);
            assertThat(blocks.get(0).get("type").asText()).isEqualTo("header");
            assertThat(blocks.get(1).get("type").asText()).isEqualTo("section");
            assertThat(blocks.get(1).has("fields")).isTrue();
            assertThat(blocks.get(2).get("type").asText()).isEqualTo("section");
            assertThat(blocks.get(2).has("text")).isTrue();
            assertThat(blocks.get(3).get("type").asText()).isEqualTo("section");
            assertThat(blocks.get(4).get("type").asText()).isEqualTo("context");
        }

        @Test
        @DisplayName("the header shows the severity emoji, severity and title as plain text with emoji on")
        void header() throws Exception {
            JsonNode header = sentBody(payload()).get("blocks").get(0);

            assertThat(header.get("text").get("type").asText()).isEqualTo("plain_text");
            assertThat(header.get("text").get("emoji").asBoolean()).isTrue();
            assertThat(header.get("text").get("text").asText()).isEqualTo(":red_circle: CRITICAL: OOM in payments");
        }

        @Test
        @DisplayName("the grid holds namespace, workload, pod and validation, in that order")
        void grid() throws Exception {
            JsonNode fields = sentBody(payload()).get("blocks").get(1).get("fields");

            assertThat(fields.size()).isEqualTo(4);
            assertThat(fields.get(0).get("text").asText()).isEqualTo("*Namespace*\n`shop`");
            assertThat(fields.get(1).get("text").asText()).isEqualTo("*Workload*\n`payments`");
            assertThat(fields.get(2).get("text").asText()).isEqualTo("*Pod*\n`payments-7d9f`");
            assertThat(fields.get(3).get("text").asText()).isEqualTo("*Validation*\nSUPPORTED");
        }

        @Test
        @DisplayName("the summary is a plain text section")
        void summary() throws Exception {
            JsonNode text = sentBody(payload()).get("blocks").get(2).get("text");

            assertThat(text.get("type").asText()).isEqualTo("plain_text");
            assertThat(text.get("text").asText()).isEqualTo("Memory limit too low");
        }

        @Test
        @DisplayName("the analysis link is a plain text link, not a button")
        void link() throws Exception {
            JsonNode block = sentBody(payload()).get("blocks").get(3);

            assertThat(block.get("type").asText()).isEqualTo("section");
            assertThat(block.get("text").get("type").asText()).isEqualTo("mrkdwn");
            assertThat(block.get("text").get("text").asText())
                    .isEqualTo("<https://ui.example.test/active-issues/diag_abc|Open analysis in Causa>");
            assertThat(block.has("accessory")).isFalse();
        }

        @Test
        @DisplayName("no block of type actions or button is sent, so Slack shows no interactivity warning")
        void noInteractiveElements() throws Exception {
            String body = sentBody(payload()).toString();

            assertThat(body).doesNotContain("\"actions\"").doesNotContain("\"button\"");
        }

        @Test
        @DisplayName("characters that would break Slack link syntax are escaped in the address")
        void linkEscaped() throws Exception {
            JsonNode node = sentBody(payloadWith("Title", "Summary", "pod-1", "https://ui.example.test/a?x=1&y=2|z>"));

            assertThat(node.get("blocks").get(3).get("text").get("text").asText())
                    .isEqualTo("<https://ui.example.test/a?x=1&amp;y=2%7Cz&gt;|Open analysis in Causa>");
        }

        @Test
        @DisplayName("without a link the link line is left out and the analysis id is still shown")
        void noLink() throws Exception {
            JsonNode blocks = sentBody(payloadWith("Title", "Summary", "pod-1", null)).get("blocks");

            assertThat(blocks.size()).isEqualTo(4);
            assertThat(blocks.get(3).get("type").asText()).isEqualTo("context");
            assertThat(blocks.get(3).get("elements").get(0).get("text").asText()).isEqualTo("Analysis `diag_abc`");
        }

        @Test
        @DisplayName("the analysis id is shown in a code span")
        void analysisId() throws Exception {
            JsonNode context = sentBody(payload()).get("blocks").get(4);

            assertThat(context.get("elements").get(0).get("text").asText()).isEqualTo("Analysis `diag_abc`");
        }

        @Test
        @DisplayName("Slack control characters in grid values are escaped so nobody can be pinged")
        void controlCharactersEscaped() throws Exception {
            JsonNode node = sentBody(payloadWith("Title", "Summary", "<!channel> & <!here>", null));
            JsonNode pod = node.get("blocks").get(1).get("fields").get(2);

            assertThat(pod.get("text").asText()).isEqualTo("*Pod*\n`&lt;!channel&gt; &amp; &lt;!here&gt;`");
            assertThat(pod.get("text").asText()).doesNotContain("<");
        }

        @Test
        @DisplayName("a backtick in a value cannot end its own code span")
        void backtickReplaced() throws Exception {
            JsonNode node = sentBody(payloadWith("Title", "Summary", "pod`x", null));

            assertThat(node.get("blocks").get(1).get("fields").get(2).get("text").asText())
                    .isEqualTo("*Pod*\n`pod'x`");
        }

        @Test
        @DisplayName("a title that is too long for a header is cut to 150 characters")
        void longHeaderCut() throws Exception {
            JsonNode node = sentBody(payloadWith("x".repeat(200), "Summary", "pod-1", null));
            String header = node.get("blocks").get(0).get("text").get("text").asText();

            assertThat(header).hasSize(SlackNotifier.MAX_HEADER);
            assertThat(header).endsWith("...");
        }

        @Test
        @DisplayName("a cut header never ends in half of an emoji pair")
        void headerCutKeepsPairs() throws Exception {
            // Title made of 4-byte characters, so the cut point can land inside a surrogate pair.
            JsonNode node = sentBody(payloadWith("\uD83D\uDE00".repeat(100), "Summary", "pod-1", null));
            String header = node.get("blocks").get(0).get("text").get("text").asText();

            assertThat(header.length()).isLessThanOrEqualTo(SlackNotifier.MAX_HEADER);
            String withoutDots = header.substring(0, header.length() - 3);
            assertThat(Character.isHighSurrogate(withoutDots.charAt(withoutDots.length() - 1))).isFalse();
        }

        @Test
        @DisplayName("the emoji follows the severity")
        void emojiBySeverity() throws Exception {
            NotificationPayload warning = new NotificationPayload("diag_abc", "T", "S", "WARNING", "w", "p", "n", "SUPPORTED", null);
            NotificationPayload info = new NotificationPayload("diag_abc", "T", "S", "INFO", "w", "p", "n", "SUPPORTED", null);

            assertThat(sentBody(warning).get("blocks").get(0).get("text").get("text").asText())
                    .startsWith(":large_yellow_circle: WARNING");
            org.mockito.Mockito.clearInvocations(httpSender);
            assertThat(sentBody(info).get("blocks").get(0).get("text").get("text").asText())
                    .startsWith(":large_blue_circle: INFO");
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
