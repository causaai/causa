package com.causa.notification;

import com.causa.common.constants.ConfigConstants.PlatformCategory;
import com.causa.common.logging.CausaLogger;
import com.causa.config.ExternalConfigCache;
import com.causa.core.domain.Alert;
import com.causa.core.domain.Diagnostic;
import com.causa.core.domain.ExternalConfig;
import com.causa.core.domain.RootCauseAnalysis;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.context.ManagedExecutor;

import java.util.List;

/**
 * Dispatches notifications to all configured external tools after a diagnosis completes.
 *
 * <p>The public entry point {@link #notifyCompleted} builds the shared payload on the calling
 * thread (cheap — no I/O), then hands <em>one independent background task per active tool</em>
 * to a {@link ManagedExecutor} and returns immediately. Each tool's network I/O therefore
 * runs in parallel; a slow or blocked tool never delays any other tool or the diagnostic pipeline.
 *
 * <p>Inactive configs ({@link ExternalConfig#isActive()} {@code == false}) and tools with no
 * registered notifier (Jira, GitHub, Instana, Datadog until PR 7) are silently skipped.
 * A per-tool failure is logged at WARN and does not affect the other tools.
 * If the executor rejects a task (shutdown or capacity exhausted), the rejection is logged
 * at WARN and swallowed so the diagnostic pipeline is never interrupted.
 * If the payload cannot be built because the diagnostic id is missing, no task is submitted
 * and one WARN is logged with {@code reason=missing_diagnostic_id}; that log line contains
 * no title, summary or link.
 *
 * @since 0.0.6
 */
@ApplicationScoped
public class NotificationService {

    private static final CausaLogger log = CausaLogger.getLogger(NotificationService.class);

    private final ManagedExecutor executor;
    private final ExternalConfigCache configCache;
    private final Instance<Notifier> notifiers;
    private final UiLinkBuilder uiLinkBuilder;

    @Inject
    public NotificationService(ManagedExecutor executor,
                               ExternalConfigCache configCache,
                               Instance<Notifier> notifiers,
                               UiLinkBuilder uiLinkBuilder) {
        this.executor       = executor;
        this.configCache    = configCache;
        this.notifiers      = notifiers;
        this.uiLinkBuilder  = uiLinkBuilder;
    }

    /**
     * Builds the shared payload and submits one background task per active, matched tool.
     * Returns immediately — the caller (the diagnostic pipeline) is never delayed by I/O.
     * Any unexpected exception during payload build or config lookup is caught, logged at WARN,
     * and swallowed so the diagnostic pipeline is never interrupted.
     * If the payload cannot be built (missing diagnostic id), logs one WARN and submits nothing.
     *
     * @param alert the alert that triggered the analysis
     * @param rca   the root cause analysis result
     * @param saved the persisted diagnostic (must have a non-blank id)
     */
    public void notifyCompleted(Alert alert, RootCauseAnalysis rca, Diagnostic saved) {
        // Guard: a missing diagnostic id means there is nothing useful to link to.
        // Checked explicitly so we never misinterpret an unrelated exception
        // from NotificationPayload as a missing-id condition.
        String diagnosticId = saved.getDiagnosticId();
        if (diagnosticId == null || diagnosticId.isBlank()) {
            log.warn("Notification not sent")
                    .field("reason", "missing_diagnostic_id")
                    .field("alertId", alert.getAlertId())
                    .log();
            return;
        }

        try {
            // Build the link and payload on the calling thread — both are cheap (no I/O).
            String link = uiLinkBuilder.diagnosisLink(diagnosticId).orElse(null);
            NotificationPayload payload = NotificationPayload.of(alert, rca, saved, link);

            // Collect all active configs from both INTEGRATION (Slack, Jira, GitHub) and
            // OBSERVABILITY (Datadog, Instana) categories, then submit one task per matched tool.
            List<ExternalConfig> configs = new java.util.ArrayList<>();
            configs.addAll(configCache.getByCategory(PlatformCategory.INTEGRATION));
            configs.addAll(configCache.getByCategory(PlatformCategory.OBSERVABILITY));

            for (ExternalConfig config : configs) {
                if (!config.isActive()) {
                    continue;
                }
                Notifier notifier = findNotifier(config.getPlatform());
                if (notifier == null) {
                    // No notifier registered for this platform (e.g. Jira, GitHub, Instana) — skip silently.
                    continue;
                }
                submitOne(config, notifier, payload);
            }
        } catch (Exception e) {
            log.warn("Notification dispatch failed unexpectedly — diagnostic pipeline unaffected")
                    .field("diagnosticId", diagnosticId)
                    .field("alertId", alert.getAlertId())
                    .field("reason", e.getMessage())
                    .log();
        }
    }

    // -------------------------------------------------------------------------
    // package-private for testing
    // -------------------------------------------------------------------------

    /**
     * Submits one background task for a single tool.
     * A {@link java.util.concurrent.RejectedExecutionException} is logged at WARN and swallowed.
     */
    void submitOne(ExternalConfig config, Notifier notifier, NotificationPayload payload) {
        try {
            executor.submit(() -> sendToOne(config, notifier, payload));
        } catch (java.util.concurrent.RejectedExecutionException e) {
            log.warn("Notification task rejected — executor at capacity or shutting down")
                    .field("platform", config.getPlatform())
                    .field("diagnosticId", payload.diagnosticId())
                    .log();
        }
    }

    private void sendToOne(ExternalConfig config, Notifier notifier, NotificationPayload payload) {
        try {
            notifier.send(config, payload);
            log.info("Notification sent")
                    .field("platform", config.getPlatform())
                    .field("diagnosticId", payload.diagnosticId())
                    .log();
        } catch (Exception e) {
            String reason = (e instanceof NotificationException ne) ? ne.reason() : "unexpected_error";
            log.warn("Notification failed")
                    .field("platform", config.getPlatform())
                    .field("diagnosticId", payload.diagnosticId())
                    .field("reason", reason)
                    .log();
        }
    }

    private Notifier findNotifier(String platform) {
        for (Notifier n : notifiers) {
            if (n.platform().equalsIgnoreCase(platform)) {
                return n;
            }
        }
        return null;
    }
}
