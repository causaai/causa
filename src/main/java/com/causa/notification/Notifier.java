package com.causa.notification;

import com.causa.core.domain.ExternalConfig;

/**
 * Sends a notification to one external platform.
 *
 * <p>Each platform (Slack, Datadog, …) provides one implementation. CDI discovers them through
 * this interface; {@code NotificationService} picks the right one by matching
 * {@link #platform()} against the saved config's platform string.
 *
 * @since 0.0.8
 */
public interface Notifier {

    /**
     * Returns the platform name this notifier handles, for example {@code "SLACK"}.
     * Must match the value stored in {@link ExternalConfig#getPlatform()}.
     */
    String platform();

    /**
     * Sends the notification described by {@code payload} using the credentials and
     * address in {@code config}.
     *
     * @param config  the saved external config that holds the platform address and credentials
     * @param payload the platform-neutral notification content
     * @throws NotificationException if the send fails for any reason; the exception carries only a
     *                               log-safe reason code — never an address, key or token
     */
    void send(ExternalConfig config, NotificationPayload payload);
}
