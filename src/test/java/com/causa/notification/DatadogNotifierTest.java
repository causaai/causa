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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("DatadogNotifier")
class DatadogNotifierTest {

    private static final String API_KEY = "dd-test-api-key-123";
    private static final String SITE_URL = "https://api.datadoghq.com";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Mock
    private HttpSender httpSender;

    private DatadogNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new DatadogNotifier(httpSender);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private ExternalConfig datadogConfig(String url, String encryptedApiKey) {
        AuthConfig auth = new AuthConfig("API_KEY", encryptedApiKey, "enc-app-key", null, null, null, null, null);
        return ExternalConfig.builder()
                .id("ext_dd_1")
                .category(PlatformCategory.OBSERVABILITY)
                .platform("DATADOG")
                .name("test-datadog")
                .url(url)
                .isActive(true)
                .authConfig(auth)
                .build();
    }

    private ExternalConfig datadogConfig() {
        return datadogConfig(SITE_URL, EncryptionUtils.encrypt(API_KEY));
    }

    private NotificationPayload payload(String severity, String link) {
        return new NotificationPayload("diag_abc", "OOM in payments", "Memory limit too low", severity,
                "payments", "payments-7d9f", "shop", "SUPPORTED", link);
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

    private JsonNode sentBody(NotificationPayload p) throws Exception {
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        notifier.send(datadogConfig(), p);
        verify(httpSender).postJson(anyString(), bodyCaptor.capture(), anyMap());
        return MAPPER.readTree(bodyCaptor.getValue());
    }

    // -------------------------------------------------------------------------
    // Platform
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("platform() returns DATADOG")
    void platform() {
        assertThat(notifier.platform()).isEqualTo("DATADOG");
    }

    // -------------------------------------------------------------------------
    // Events address
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("events address")
    class EventsAddress {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({
                "https://api.datadoghq.com,    https://event-management-intake.datadoghq.com/api/v2/events",
                "https://api.datadoghq.eu,     https://event-management-intake.datadoghq.eu/api/v2/events",
                "https://api.ddog-gov.com,     https://event-management-intake.ddog-gov.com/api/v2/events",
                "https://api.us5.datadoghq.com, https://event-management-intake.us5.datadoghq.com/api/v2/events",
                "https://api.datadoghq.com/,   https://event-management-intake.datadoghq.com/api/v2/events",
                "https://API.datadoghq.com,    https://event-management-intake.datadoghq.com/api/v2/events"
        })
        void derivedForEachSite(String saved, String expected) {
            ArgumentCaptor<String> urlCaptor = ArgumentCaptor.forClass(String.class);

            notifier.send(datadogConfig(saved, EncryptionUtils.encrypt(API_KEY)), payload());

            verify(httpSender).postJson(urlCaptor.capture(), anyString(), anyMap());
            assertThat(urlCaptor.getValue()).isEqualTo(expected);
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "https://datadoghq.com",
                "https://app.datadoghq.com",
                "https://evil.example.test",
                "https://api.",
                "not a url",
                "api.datadoghq.com"
        })
        @DisplayName("a host that does not start with api. fails with invalid_site and posts nothing")
        void invalidSite(String saved) {
            assertThatThrownBy(() -> notifier.send(datadogConfig(saved, EncryptionUtils.encrypt(API_KEY)), payload()))
                    .isInstanceOf(NotificationException.class)
                    .extracting("reason").isEqualTo("invalid_site");
            verifyNoInteractions(httpSender);
        }

        @Test
        @DisplayName("a missing site address fails with missing_site_url and posts nothing")
        void missingSite() {
            assertThatThrownBy(() -> notifier.send(datadogConfig(null, EncryptionUtils.encrypt(API_KEY)), payload()))
                    .isInstanceOf(NotificationException.class)
                    .extracting("reason").isEqualTo("missing_site_url");
            verifyNoInteractions(httpSender);
        }

        @Test
        @DisplayName("the invalid_site error carries neither the address nor a cause")
        void invalidSiteIsLogSafe() {
            String secretish = "https://secret-host.example.test/path?token=abc";
            assertThatThrownBy(() -> notifier.send(datadogConfig(secretish, EncryptionUtils.encrypt(API_KEY)), payload()))
                    .isInstanceOf(NotificationException.class)
                    .hasMessage("invalid_site")
                    .hasNoCause();
        }
    }

    // -------------------------------------------------------------------------
    // API key header
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("DD-API-KEY header")
    class ApiKeyHeader {

        @Test
        @DisplayName("holds the decrypted API key")
        void decryptedKey() {
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);

            notifier.send(datadogConfig(), payload());

            verify(httpSender).postJson(anyString(), anyString(), headers.capture());
            assertThat(headers.getValue()).containsExactly(Map.entry("DD-API-KEY", API_KEY));
        }

        @Test
        @DisplayName("a missing API key fails with missing_api_key and posts nothing")
        void missingKey() {
            assertThatThrownBy(() -> notifier.send(datadogConfig(SITE_URL, null), payload()))
                    .isInstanceOf(NotificationException.class)
                    .extracting("reason").isEqualTo("missing_api_key");
            verifyNoInteractions(httpSender);
        }

        @Test
        @DisplayName("a key that cannot be decrypted fails with decrypt_failed, without the value or a cause")
        void undecryptableKey() {
            assertThatThrownBy(() -> notifier.send(datadogConfig(SITE_URL, "not-encrypted-value"), payload()))
                    .isInstanceOf(NotificationException.class)
                    .hasMessage("decrypt_failed")
                    .hasNoCause();
            verifyNoInteractions(httpSender);
        }
    }

    // -------------------------------------------------------------------------
    // Body
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("event body")
    class Body {

        @Test
        @DisplayName("has the event type, alert category, title, message and aggregation key")
        void shape() throws Exception {
            NotificationPayload p = payload();

            JsonNode data = sentBody(p).path("data");
            JsonNode attrs = data.path("attributes");

            assertThat(data.path("type").asText()).isEqualTo("event");
            assertThat(attrs.path("category").asText()).isEqualTo("alert");
            assertThat(attrs.path("title").asText()).isEqualTo("Causa analysis ready: OOM in payments");
            assertThat(attrs.path("message").asText()).isEqualTo(p.toText());
            assertThat(attrs.path("aggregation_key").asText()).isEqualTo("causa-diag_abc");
            assertThat(attrs.path("integration_id").asText()).isEqualTo("custom-events");
        }

        @Test
        @DisplayName("tags carry source, analysis id, severity, workload and namespace")
        void tags() throws Exception {
            JsonNode tags = sentBody(payload()).path("data").path("attributes").path("tags");

            assertThat(MAPPER.convertValue(tags, String[].class)).containsExactly(
                    "source:causa",
                    "diagnostic_id:diag_abc",
                    "severity:CRITICAL",
                    "workload:payments",
                    "namespace:shop");
        }

        @Test
        @DisplayName("status is error for CRITICAL")
        void criticalIsError() throws Exception {
            JsonNode inner = sentBody(payload("CRITICAL", null)).path("data").path("attributes").path("attributes");
            assertThat(inner.path("status").asText()).isEqualTo("error");
        }

        @ParameterizedTest
        @ValueSource(strings = {"critical", "Critical"})
        @DisplayName("status is error for CRITICAL in any letter case")
        void criticalAnyCaseIsError(String severity) throws Exception {
            JsonNode inner = sentBody(payload(severity, null)).path("data").path("attributes").path("attributes");
            assertThat(inner.path("status").asText()).isEqualTo("error");
        }

        @Test
        @DisplayName("a payload built from a real critical alert has status error")
        void realCriticalAlertIsError() throws Exception {
            JsonNode inner = sentBody(payload()).path("data").path("attributes").path("attributes");
            assertThat(inner.path("status").asText()).isEqualTo("error");
        }

        @ParameterizedTest
        @ValueSource(strings = {"WARNING", "INFO", "-"})
        @DisplayName("status is warn for anything else")
        void otherIsWarn(String severity) throws Exception {
            JsonNode inner = sentBody(payload(severity, null)).path("data").path("attributes").path("attributes");
            assertThat(inner.path("status").asText()).isEqualTo("warn");
        }

        @Test
        @DisplayName("a given link is sent as a resource link")
        void linkIncluded() throws Exception {
            JsonNode links = sentBody(payload("CRITICAL", "https://ui.example.test/active-issues/diag_abc"))
                    .path("data").path("attributes").path("attributes").path("links");

            assertThat(links).hasSize(1);
            assertThat(links.get(0).path("category").asText()).isEqualTo("resource");
            assertThat(links.get(0).path("title").asText()).isEqualTo("Open in Causa");
            assertThat(links.get(0).path("url").asText()).isEqualTo("https://ui.example.test/active-issues/diag_abc");
        }

        @Test
        @DisplayName("no link leaves links out, because Datadog requires a url")
        void linkOmitted() throws Exception {
            JsonNode inner = sentBody(payload("CRITICAL", null)).path("data").path("attributes").path("attributes");
            assertThat(inner.has("links")).isFalse();
        }

        @Test
        @DisplayName("a link longer than 2048 characters is left out of the links and of the message")
        void tooLongLinkOmitted() throws Exception {
            String longLink = "https://ui.example.test/" + "a".repeat(DatadogNotifier.MAX_LINK);
            JsonNode attrs = sentBody(payload("CRITICAL", longLink)).path("data").path("attributes");

            assertThat(attrs.path("attributes").has("links")).isFalse();
            assertThat(attrs.path("message").asText()).doesNotContain(longLink).doesNotContain("Open in Causa");
        }

        @Test
        @DisplayName("aggregation key is cut at 100 characters")
        void aggregationKeyLimit() throws Exception {
            String id = "0123456789".repeat(30);
            NotificationPayload longId = new NotificationPayload(id, "t", "s", "CRITICAL", "w", "p", "n", "v", null);

            JsonNode attrs = sentBody(longId).path("data").path("attributes");

            assertThat(attrs.path("aggregation_key").asText())
                    .isEqualTo(("causa-" + id).substring(0, DatadogNotifier.MAX_AGGREGATION_KEY - 3) + "...");
        }

        @Test
        @DisplayName("each tag is cut at 200 characters")
        void tagLimit() throws Exception {
            NotificationPayload longWorkload = new NotificationPayload("diag_abc", "t", "s", "CRITICAL",
                    "w".repeat(300), "p", "n", "v", null);

            JsonNode tags = sentBody(longWorkload).path("data").path("attributes").path("tags");

            assertThat(tags).hasSize(5);
            tags.forEach(tag -> assertThat(tag.asText().length()).isLessThanOrEqualTo(DatadogNotifier.MAX_TAG));
            assertThat(tags.get(3).asText()).startsWith("workload:www").endsWith("...");
        }
    }

    // -------------------------------------------------------------------------
    // Sender failures
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("sender failures")
    class SenderFailures {

        @Test
        @DisplayName("a sender failure is passed up with its reason, and the reason has no key or address")
        void failurePassedUp() {
            doThrow(new NotificationException("http_403")).when(httpSender).postJson(anyString(), anyString(), any());

            assertThatThrownBy(() -> notifier.send(datadogConfig(), payload()))
                    .isInstanceOf(NotificationException.class)
                    .extracting("reason").isEqualTo("http_403");
        }

        @Test
        @DisplayName("no exception message from the notifier contains the API key")
        void noKeyInErrors() {
            doThrow(new NotificationException("timeout")).when(httpSender).postJson(anyString(), anyString(), any());

            assertThatThrownBy(() -> notifier.send(datadogConfig(), payload()))
                    .satisfies(e -> assertThat(String.valueOf(e.getMessage())).doesNotContain(API_KEY));
        }
    }
}
