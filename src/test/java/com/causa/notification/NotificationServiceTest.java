package com.causa.notification;

import com.causa.common.constants.AlertConstants.AlertSeverity;
import com.causa.common.constants.AlertConstants.AlertStatus;
import com.causa.common.constants.ConfigConstants.PlatformCategory;
import com.causa.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.config.ExternalConfigCache;
import com.causa.core.domain.Alert;
import com.causa.core.domain.AuthConfig;
import com.causa.core.domain.Diagnostic;
import com.causa.core.domain.ExternalConfig;
import com.causa.core.domain.RootCauseAnalysis;
import jakarta.enterprise.inject.Instance;
import org.eclipse.microprofile.context.ManagedExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link NotificationService}.
 *
 * <p>Routing, payload, and loop tests call {@link NotificationService#notifyCompleted} directly
 * with a synchronous executor stub so the task body runs on the calling thread.
 * Async and rejection tests use a no-op / throwing executor mock so the task body is never run.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("NotificationService")
class NotificationServiceTest {

    @Mock
    private ManagedExecutor executor;

    @Mock
    private ExternalConfigCache configCache;

    @Mock
    private Instance<Notifier> notifiers;

    @Mock
    private UiLinkBuilder uiLinkBuilder;

    @Mock
    private Notifier slackNotifier;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(executor, configCache, notifiers, uiLinkBuilder);
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    private static Alert alert(String alertId) {
        return Alert.builder()
                .alertId(alertId)
                .alertName("HighMemory")
                .alertTimestamp(Instant.parse("2026-01-01T00:00:00Z"))
                .severity(AlertSeverity.CRITICAL)
                .status(AlertStatus.PROCESSING)
                .workloadInfo(Alert.WorkloadInfo.of("pod-1", "app", "default", "cluster-1", "Deployment"))
                .workloadName("payments")
                .build();
    }

    private static Diagnostic saved(String diagnosticId) {
        return Diagnostic.builder()
                .diagnosticId(diagnosticId)
                .alertId("alert-1")
                .status(DiagnosticStatus.COMPLETED)
                .generatedAt(Instant.parse("2026-01-01T00:01:00Z"))
                .validationResult("SUPPORTED")
                .build();
    }

    private static RootCauseAnalysis rca() {
        return new RootCauseAnalysis(
                "OOM in payments", "Memory limit too low", "desc", "tech", null,
                "root cause", List.of(), List.of(), List.of(), null, null);
    }

    private static AuthConfig noAuth() {
        return new AuthConfig(null, null, null, null, null, null, null, null);
    }

    private ExternalConfig slackConfig() {
        return ExternalConfig.builder()
                .id("cfg-slack-1")
                .category(PlatformCategory.INTEGRATION)
                .platform("SLACK")
                .name("Test Slack")
                .authConfig(new AuthConfig(null, "enc-webhook", null, null, null, null, null, null))
                .build();
    }

    private ExternalConfig inactiveSlackConfig() {
        return ExternalConfig.builder()
                .id("cfg-slack-inactive")
                .category(PlatformCategory.INTEGRATION)
                .platform("SLACK")
                .name("Inactive Slack")
                .isActive(false)
                .authConfig(new AuthConfig(null, "enc-webhook", null, null, null, null, null, null))
                .build();
    }

    private ExternalConfig unknownConfig() {
        return ExternalConfig.builder()
                .id("cfg-jira-1")
                .category(PlatformCategory.INTEGRATION)
                .platform("JIRA")
                .name("Test Jira")
                .authConfig(new AuthConfig(null, "enc-token", null, null, null, null, null, null))
                .build();
    }

    /** Stubs the executor to run submitted tasks synchronously on the calling thread. */
    private void stubExecutorRunsInline() {
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        }).when(executor).submit(any(Runnable.class));
    }

    /** Makes the {@link Instance<Notifier>} iterable with the given notifiers. */
    @SuppressWarnings("unchecked")
    private void stubNotifiers(Notifier... notifierArray) {
        Iterator<Notifier> iter = List.of(notifierArray).iterator();
        when(notifiers.iterator()).thenReturn(iter);
    }

    // -------------------------------------------------------------------------
    // Fully async: notifyCompleted must not block the caller
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("notifyCompleted — fully async")
    class FullyAsync {

        @Test
        @DisplayName("submits tasks to the executor and returns without blocking on I/O; the captured task does send")
        void submitsTasksAndReturnsImmediately() {
            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.empty());
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(slackConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());
            when(slackNotifier.platform()).thenReturn("SLACK");
            stubNotifiers(slackNotifier);
            // Executor is a mock — it does NOT run the submitted task on the calling thread.

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            // 1. Async guarantee: the notifier was not called yet (I/O deferred to background).
            ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);
            verify(executor, times(1)).submit(taskCaptor.capture());
            verify(slackNotifier, never()).send(any(), any());

            // 2. Task content: running the captured task does reach the notifier.
            taskCaptor.getValue().run();
            verify(slackNotifier, times(1)).send(any(), any());
        }

        @Test
        @DisplayName("executor rejection does not propagate — diagnostic pipeline is isolated")
        void rejectedExecutionDoesNotPropagate() {
            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.empty());
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(slackConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());
            when(slackNotifier.platform()).thenReturn("SLACK");
            stubNotifiers(slackNotifier);
            doThrow(new RejectedExecutionException("at capacity"))
                    .when(executor).submit(any(Runnable.class));

            assertDoesNotThrow(() -> service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc")));
        }

        @Test
        @DisplayName("one task is submitted per active matched tool, not one task for all")
        void oneTaskPerTool() {
            Notifier datadogNotifier = mock(Notifier.class);
            ExternalConfig ddConfig = ExternalConfig.builder()
                    .id("cfg-dd-1").category(PlatformCategory.OBSERVABILITY).platform("DATADOG")
                    .name("Datadog").authConfig(noAuth()).build();

            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.empty());
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(slackConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of(ddConfig));
            when(slackNotifier.platform()).thenReturn("SLACK");
            when(datadogNotifier.platform()).thenReturn("DATADOG");
            @SuppressWarnings("unchecked")
            Iterator<Notifier> iter1 = List.of(slackNotifier).iterator();
            @SuppressWarnings("unchecked")
            Iterator<Notifier> iter2 = List.of(datadogNotifier).iterator();
            when(notifiers.iterator()).thenReturn(iter1, iter2);

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            // Two configs, two matched notifiers → two separate tasks submitted
            verify(executor, times(2)).submit(any(Runnable.class));
        }

        @Test
        @DisplayName("unexpected exception during dispatch does not propagate — diagnostic pipeline is isolated")
        void unexpectedExceptionDoesNotPropagate() {
            when(uiLinkBuilder.diagnosisLink(any())).thenThrow(new RuntimeException("unexpected"));

            assertDoesNotThrow(() -> service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc")));
        }
    }

    // -------------------------------------------------------------------------
    // Routing — executor runs tasks inline so we can inspect notifier calls
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("notifyCompleted — routing")
    class Routing {

        @Test
        @DisplayName("a Slack config goes to the Slack notifier")
        void slackConfigRoutedToSlackNotifier() {
            stubExecutorRunsInline();
            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.of("https://ui.example.test/active-issues/diag_abc"));
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(slackConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());
            when(slackNotifier.platform()).thenReturn("SLACK");
            stubNotifiers(slackNotifier);

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            ArgumentCaptor<NotificationPayload> captor = ArgumentCaptor.forClass(NotificationPayload.class);
            verify(slackNotifier, times(1)).send(eq(slackConfig()), captor.capture());
            assertThat(captor.getValue().diagnosticId()).isEqualTo("diag_abc");
        }

        @Test
        @DisplayName("a config with an unknown platform (JIRA) is skipped — no task submitted")
        void unknownPlatformSkipped() {
            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.empty());
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(unknownConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());
            stubNotifiers(slackNotifier);
            when(slackNotifier.platform()).thenReturn("SLACK");

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            verify(executor, never()).submit(any(Runnable.class));
        }

        @Test
        @DisplayName("an inactive Slack config is skipped — no task submitted")
        void inactiveConfigSkipped() {
            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.empty());
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(inactiveSlackConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            verify(executor, never()).submit(any(Runnable.class));
            verifyNoInteractions(notifiers);
        }
    }

    // -------------------------------------------------------------------------
    // Isolation: a failure on one tool must not stop others
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("sendToOne — isolation")
    class Isolation {

        @Test
        @DisplayName("if one notifier throws, the other tool's task is still submitted and runs")
        void oneFailureDoesNotBlockOthers() {
            Notifier failing = mock(Notifier.class);
            Notifier working = mock(Notifier.class);
            ExternalConfig cfgA = ExternalConfig.builder()
                    .id("cfg-a").category(PlatformCategory.INTEGRATION).platform("TOOL_A")
                    .name("Tool A").authConfig(noAuth()).build();
            ExternalConfig cfgB = ExternalConfig.builder()
                    .id("cfg-b").category(PlatformCategory.INTEGRATION).platform("TOOL_B")
                    .name("Tool B").authConfig(noAuth()).build();

            stubExecutorRunsInline();
            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.empty());
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(cfgA, cfgB));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());
            when(failing.platform()).thenReturn("TOOL_A");
            when(working.platform()).thenReturn("TOOL_B");
            doThrow(new NotificationException("http_500")).when(failing).send(any(), any());

            // Both notifiers are present in every iterator — platform matching is exercised on
            // each lookup. A bug that always returns the first notifier regardless of platform
            // would route TOOL_B's config to failing, causing working.send to never be called.
            List<Notifier> both = List.of(failing, working);
            when(notifiers.iterator()).thenAnswer(inv -> both.iterator());

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            verify(failing, times(1)).send(any(), any());
            verify(working, times(1)).send(any(), any());
        }
    }

    // -------------------------------------------------------------------------
    // Link
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("notifyCompleted — link")
    class Link {

        @Test
        @DisplayName("the payload sent to the notifier carries the link from UiLinkBuilder")
        void payloadCarriesLink() {
            stubExecutorRunsInline();
            String expectedLink = "https://ui.example.test/active-issues/diag_abc";
            when(uiLinkBuilder.diagnosisLink("diag_abc")).thenReturn(Optional.of(expectedLink));
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(slackConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());
            when(slackNotifier.platform()).thenReturn("SLACK");
            stubNotifiers(slackNotifier);

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            ArgumentCaptor<NotificationPayload> captor = ArgumentCaptor.forClass(NotificationPayload.class);
            verify(slackNotifier).send(any(), captor.capture());
            assertThat(captor.getValue().link()).isEqualTo(expectedLink);
        }

        @Test
        @DisplayName("the payload link is null when UiLinkBuilder returns empty")
        void payloadHasNoLinkWhenBaseAddressEmpty() {
            stubExecutorRunsInline();
            when(uiLinkBuilder.diagnosisLink(any())).thenReturn(Optional.empty());
            when(configCache.getByCategory(PlatformCategory.INTEGRATION)).thenReturn(List.of(slackConfig()));
            when(configCache.getByCategory(PlatformCategory.OBSERVABILITY)).thenReturn(List.of());
            when(slackNotifier.platform()).thenReturn("SLACK");
            stubNotifiers(slackNotifier);

            service.notifyCompleted(alert("alert-1"), rca(), saved("diag_abc"));

            ArgumentCaptor<NotificationPayload> captor = ArgumentCaptor.forClass(NotificationPayload.class);
            verify(slackNotifier).send(any(), captor.capture());
            assertThat(captor.getValue().link()).isNull();
        }
    }

    // -------------------------------------------------------------------------
    // No id, no message
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("notifyCompleted — missing diagnostic id")
    class MissingDiagnosticId {

        @Test
        @DisplayName("when id is null, no task is submitted and cache/notifiers are never touched")
        void noTaskSubmittedWhenIdMissing() {
            Diagnostic noId = mock(Diagnostic.class);
            when(noId.getDiagnosticId()).thenReturn(null);

            service.notifyCompleted(alert("alert-1"), rca(), noId);

            verify(executor, never()).submit(any(Runnable.class));
            verifyNoInteractions(uiLinkBuilder);
            verifyNoInteractions(configCache);
            verifyNoInteractions(notifiers);
        }

        @Test
        @DisplayName("when id is blank, no task is submitted")
        void noTaskSubmittedWhenIdBlank() {
            Diagnostic noId = mock(Diagnostic.class);
            when(noId.getDiagnosticId()).thenReturn("   ");

            service.notifyCompleted(alert("alert-1"), rca(), noId);

            verify(executor, never()).submit(any(Runnable.class));
            verifyNoInteractions(uiLinkBuilder);
        }

        @Test
        @DisplayName("when id is missing, notifyCompleted does not throw")
        void doesNotThrowWhenIdMissing() {
            Diagnostic noId = mock(Diagnostic.class);
            when(noId.getDiagnosticId()).thenReturn(null);

            assertDoesNotThrow(() -> service.notifyCompleted(alert("alert-1"), rca(), noId));
        }
    }
}
