package com.causa.notification;

import com.causa.core.domain.ExternalConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.Map;

/**
 * Sends a notification to a Slack incoming webhook.
 *
 * <p>The saved {@link ExternalConfig} for Slack stores the webhook URL in
 * {@code ExternalConfig.url}. This notifier reads it directly and POSTs
 * {@code {"text": "<payload text>"}} to that address. No decryption is needed
 * and the bot token ({@code authConfig.token}) is not used.
 *
 * <p>No host rule is applied; the address is used as it is.
 *
 * @since 0.0.6
 */
@ApplicationScoped
public class SlackNotifier implements Notifier {

    static final String PLATFORM = "SLACK";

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
     * Reads the webhook URL from {@code config.getUrl()} and POSTs
     * {@code {"text": "<payload.toText()>"}} to it.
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
            return MAPPER.writeValueAsString(Map.of("text", payload.toText()));
        } catch (JsonProcessingException e) {
            // Should never happen for a plain string map.
            throw new NotificationException("body_error", e);
        }
    }
}
