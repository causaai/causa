package com.causa.notification;

import com.causa.common.utils.EncryptionUtils;
import com.causa.core.domain.ExternalConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.Map;

/**
 * Sends a notification to a Slack incoming webhook.
 *
 * <p>The saved {@link ExternalConfig} for Slack stores the encrypted webhook URL in
 * {@code authConfig.token()}. This notifier decrypts it and POSTs
 * {@code {"text": "<payload text>"}} to that address.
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
     * Decrypts the webhook URL from {@code config.authConfig().token()} and POSTs
     * {@code {"text": "<payload.toText()>"}} to it.
     *
     * @throws NotificationException if decryption fails or the HTTP send fails; the reason code
     *                               is log-safe and never contains the webhook address
     */
    @Override
    public void send(ExternalConfig config, NotificationPayload payload) {
        String webhookUrl = decryptWebhookUrl(config);
        String body = buildBody(payload);
        LOG.infof("Sending Slack notification for analysis %s", payload.diagnosticId());
        sender.postJson(webhookUrl, body, Map.of());
    }

    private static String decryptWebhookUrl(ExternalConfig config) {
        String encrypted = config.getAuthConfig() == null ? null : config.getAuthConfig().token();
        if (encrypted == null || encrypted.isBlank()) {
            throw new NotificationException("missing_webhook_url");
        }
        try {
            return EncryptionUtils.decrypt(encrypted);
        } catch (Exception e) {
            // Do not retain the cause — it may contain the encrypted token value.
            throw new NotificationException("decrypt_error");
        }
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
