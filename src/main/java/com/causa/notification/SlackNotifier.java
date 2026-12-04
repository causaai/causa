package com.causa.notification;

import com.causa.core.domain.ExternalConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends a notification to a Slack incoming webhook.
 *
 * <p>The saved {@link ExternalConfig} for Slack stores the webhook URL in
 * {@code ExternalConfig.url}. This notifier reads it directly and POSTs a Slack Block Kit message
 * to that address: a header with the severity and title, a grid with namespace, workload, pod and
 * validation result, the summary, a link that opens the analysis, and the analysis id. The top-level
 * {@code text} is a plain fallback shown in push notifications and on clients that cannot show blocks.
 * No decryption is needed and the bot token ({@code authConfig.token}) is not used.
 *
 * <p>No host rule is applied; the address is used as it is.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class SlackNotifier implements Notifier {

    static final String PLATFORM = "SLACK";

    /** Slack allows at most 150 characters in a header block. */
    static final int MAX_HEADER = 150;
    private static final String ELLIPSIS = "...";

    private static final Logger LOG = Logger.getLogger(SlackNotifier.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpSender sender;

    public SlackNotifier() {
        this(new HttpSender());
    }

    /** Package-private constructor for testing — allows injecting a mock {@link HttpSender}. */
    SlackNotifier(HttpSender sender) {
        this.sender = sender;
    }

    @Override
    public String platform() {
        return PLATFORM;
    }

    /**
     * Reads the webhook URL from {@code config.getUrl()} and POSTs the Block Kit message to it.
     *
     * @throws NotificationException if the webhook URL is missing or the HTTP send fails; the
     *                               reason code is log-safe and never contains the webhook address
     */
    @Override
    public void send(ExternalConfig config, NotificationPayload payload) {
        String webhookUrl = resolveWebhookUrl(config);
        String body = buildBody(payload);
        LOG.infof("Sending Slack notification for analysis %s", payload.diagnosticId());
        sender.postJson(webhookUrl, body, Map.of());
    }

    private static String resolveWebhookUrl(ExternalConfig config) {
        String url = config.getUrl();
        if (url == null || url.isBlank()) {
            throw new NotificationException("missing_webhook_url");
        }
        return url;
    }

    private static String buildBody(NotificationPayload payload) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("text", fallbackText(payload));
            body.put("blocks", buildBlocks(payload));
            return MAPPER.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            // Should never happen for plain string maps and lists.
            throw new NotificationException("body_error", e);
        }
    }

    /** Plain one-line text for push notifications and clients that cannot show blocks. */
    private static String fallbackText(NotificationPayload p) {
        return p.severity() + ": " + p.title() + " (" + p.workload() + ", " + p.namespace() + ")";
    }

    private static List<Map<String, Object>> buildBlocks(NotificationPayload p) {
        List<Map<String, Object>> blocks = new ArrayList<>();

        // Header: severity emoji + severity + title. plain_text, so no escaping is needed.
        blocks.add(Map.of(
                "type", "header",
                "text", plainText(cut(severityEmoji(p.severity()) + " " + p.severity() + ": " + p.title(), MAX_HEADER))));

        // Grid: two columns on desktop, stacked on mobile.
        blocks.add(Map.of(
                "type", "section",
                "fields", List.of(
                        field("Namespace", p.namespace()),
                        field("Workload", p.workload()),
                        field("Pod", p.podName()),
                        Map.of("type", "mrkdwn", "text", "*Validation*\n" + escape(p.validationResult())))));

        // Summary: plain_text, so no escaping is needed.
        blocks.add(Map.of("type", "section", "text", plainText(p.summary())));

        // Link: a plain mrkdwn link, not a button. A button, even one that only opens a URL, makes Slack show a
        // warning icon unless the Slack app behind the webhook has Interactivity enabled, which we cannot control.
        // Left out when there is no link.
        if (p.link() != null) {
            blocks.add(Map.of(
                    "type", "section",
                    "text", Map.of("type", "mrkdwn", "text", "<" + linkTarget(p.link()) + "|Open analysis in Causa>")));
        }

        // The analysis id is always shown, so the analysis can be found even without a link.
        blocks.add(Map.of(
                "type", "context",
                "elements", List.of(Map.of("type", "mrkdwn", "text", "Analysis `" + escape(p.diagnosticId()) + "`"))));

        return blocks;
    }

    private static Map<String, Object> field(String label, String value) {
        return Map.of("type", "mrkdwn", "text", "*" + label + "*\n`" + escape(value) + "`");
    }

    private static Map<String, Object> plainText(String text) {
        return Map.of("type", "plain_text", "text", text, "emoji", true);
    }

    private static String severityEmoji(String severity) {
        return switch (severity) {
            case "CRITICAL" -> ":red_circle:";
            case "WARNING" -> ":large_yellow_circle:";
            default -> ":large_blue_circle:";
        };
    }

    /**
     * Escapes the three characters Slack treats as control characters in mrkdwn text, so a value such as
     * {@code <!channel>} is shown as text and cannot ping anyone. Backticks are replaced so a value cannot
     * end its own code span.
     */
    static String escape(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("`", "'");
    }

    /** Makes a URL safe inside Slack's {@code <url|label>} syntax. */
    private static String linkTarget(String url) {
        return escape(url).replace("|", "%7C");
    }

    private static String cut(String value, int max) {
        if (value.length() <= max) {
            return value;
        }
        int limit = max - ELLIPSIS.length();
        // Do not split a surrogate pair.
        if (limit > 0 && Character.isHighSurrogate(value.charAt(limit - 1))) {
            limit--;
        }
        return value.substring(0, limit) + ELLIPSIS;
    }
}
