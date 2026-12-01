package com.causa.notification;

import com.causa.core.domain.Alert;
import com.causa.core.domain.Diagnostic;
import com.causa.core.domain.RootCauseAnalysis;

/**
 * The platform-neutral content of one notification. Built once per analysis and shared by every
 * notifier; each notifier decides how to show the fields.
 *
 * <p>Every field is a non-null string. A missing value is shown as {@code "-"}, except {@code link}, which is
 * {@code null} when the UI address is not known. The rules (trim, cut to length, {@code "-"} for empty) are applied
 * in the constructor, so they hold however the record is created. A payload without a {@code diagnosticId} cannot be
 * created. There is no network access and no CDI here.
 *
 * @param diagnosticId     id of the saved analysis; required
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
     * Applies the rules to every field: trim, cut to the field's limit, and {@code "-"} for null or blank.
     * A null or blank {@code link} becomes {@code null}.
     *
     * @throws IllegalArgumentException if {@code diagnosticId} is null or blank. The message contains no payload text,
     *                                  so it is safe to log.
     */
    public NotificationPayload {
        if (diagnosticId == null || diagnosticId.isBlank()) {
            throw new IllegalArgumentException("diagnosticId is required");
        }
        diagnosticId = diagnosticId.strip();
        title = clean(title, MAX_TITLE);
        summary = clean(summary, MAX_SUMMARY);
        severity = clean(severity, MAX_SHORT);
        workload = clean(workload, MAX_SHORT);
        podName = clean(podName, MAX_SHORT);
        namespace = clean(namespace, MAX_SHORT);
        validationResult = clean(validationResult, MAX_SHORT);
        link = link == null || link.isBlank() ? null : link.strip();
    }

    /**
     * Builds the payload from a saved diagnostic. The values are passed on as they are and cleaned by the constructor.
     *
     * @param alert the alert that started the analysis
     * @param rca   the root cause analysis result
     * @param saved the saved diagnostic
     * @param link  finished link to the analysis page (see {@link UiLinkBuilder}); blank or {@code null} means no link
     * @throws IllegalArgumentException if the saved diagnostic has no id
     */
    public static NotificationPayload of(Alert alert, RootCauseAnalysis rca, Diagnostic saved, String link) {
        Alert.WorkloadInfo info = alert.getWorkloadInfo();
        return new NotificationPayload(
                saved.getDiagnosticId(),
                rca == null ? null : rca.issueTitle(),
                rca == null ? null : rca.issueSummary(),
                alert.getSeverity() == null ? null : alert.getSeverity().name(),
                alert.getWorkloadName(),
                info == null ? null : info.podName(),
                info == null ? null : info.namespace(),
                saved.getValidationResult(),
                link);
    }

    /**
     * Plain text used by Slack, and later by the message field of other tools. The analysis id is always shown, so the
     * analysis can be found even without a link. The link line is left out when there is no link.
     */
    public String toText() {
        StringBuilder sb = new StringBuilder("Causa analysis ready: ").append(title)
                .append("\nSeverity: ").append(severity)
                .append(" | Workload: ").append(workload)
                .append(" | Pod: ").append(podName)
                .append(" | Namespace: ").append(namespace)
                .append(" | Validation Result: ").append(validationResult)
                .append("\n").append(summary)
                .append("\nAnalysis: ").append(diagnosticId);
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
        if (trimmed.length() <= max) {
            return trimmed;
        }
        int limit = max - ELLIPSIS.length();
        // Avoid splitting a supplementary Unicode character (represented as a surrogate pair in UTF-16).
        // If the character just before the truncation boundary is a high surrogate, decrement the limit
        // by 1 to exclude it, preventing an unpaired surrogate from corrupting downstream encoding.
        if (limit > 0 && Character.isHighSurrogate(trimmed.charAt(limit - 1))) {
            limit--;
        }
        return trimmed.substring(0, limit) + ELLIPSIS;
    }
}
