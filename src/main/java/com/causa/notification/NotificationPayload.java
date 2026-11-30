package com.causa.notification;

import com.causa.core.domain.Alert;
import com.causa.core.domain.Diagnostic;
import com.causa.core.domain.RootCauseAnalysis;

/**
 * The platform-neutral content of one notification. Built once per analysis and shared by every
 * notifier; each notifier decides how to show the fields.
 *
 * <p>Every field is a non-null string. A missing value is shown as {@code "-"}, except {@code link}, which is
 * {@code null} when the UI address is not known. There is no network access and no CDI here.
 *
 * @param diagnosticId     id of the saved analysis
 * @param title            RCA issue title, trimmed and cut at {@value #MAX_TITLE} characters
 * @param summary          RCA issue summary, trimmed and cut at {@value #MAX_SUMMARY} characters
 * @param severity         alert severity name, for example {@code CRITICAL}
 * @param workload         alert workload name
 * @param podName          name of the pod the alert fired on
 * @param namespace        namespace of that pod
 * @param validationResult saved validation result, for example {@code SUPPORTED}
 * @param link             URL of the analysis page in the Causa UI, or {@code null} when there is no link
 * @since 0.0.6
 */
public record NotificationPayload(
        String diagnosticId,
        String title,
        String summary,
        String severity,
        String workload,
        String podName,
        String namespace,
        String validationResult,
        String link) {

    static final int MAX_TITLE = 200;
    static final int MAX_SUMMARY = 1000;
    static final int MAX_SHORT = 200;
    static final String EMPTY = "-";
    private static final String ELLIPSIS = "...";

    /**
     * Builds the payload from a saved diagnostic.
     *
     * @param alert the alert that started the analysis
     * @param rca   the root cause analysis result
     * @param saved the saved diagnostic
     * @param link  finished link to the analysis page (see {@link UiLinkBuilder}); blank or {@code null} means no link
     */
    public static NotificationPayload of(Alert alert, RootCauseAnalysis rca, Diagnostic saved, String link) {
        Alert.WorkloadInfo info = alert.getWorkloadInfo();
        return new NotificationPayload(
                saved.getDiagnosticId(),
                clean(rca == null ? null : rca.issueTitle(), MAX_TITLE),
                clean(rca == null ? null : rca.issueSummary(), MAX_SUMMARY),
                alert.getSeverity() == null ? EMPTY : alert.getSeverity().name(),
                clean(alert.getWorkloadName(), MAX_SHORT),
                clean(info == null ? null : info.podName(), MAX_SHORT),
                clean(info == null ? null : info.namespace(), MAX_SHORT),
                clean(saved.getValidationResult(), MAX_SHORT),
                link == null || link.isBlank() ? null : link.strip());
    }

    /** Plain text used by Slack, and later by the message field of other tools. The link line is left out when there is no link. */
    public String toText() {
        StringBuilder sb = new StringBuilder("Causa analysis ready: ").append(title)
                .append("\nSeverity: ").append(severity)
                .append(" | Workload: ").append(workload)
                .append(" | Pod: ").append(podName)
                .append(" | Namespace: ").append(namespace)
                .append(" | Validation: ").append(validationResult)
                .append("\n").append(summary);
        if (link != null) {
            sb.append("\nOpen in Causa: ").append(link);
        }
        return sb.toString();
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) {
            return EMPTY;
        }
        String trimmed = value.strip();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max - ELLIPSIS.length()) + ELLIPSIS;
    }
}
