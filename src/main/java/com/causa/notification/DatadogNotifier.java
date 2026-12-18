package com.causa.notification;

import com.causa.common.utils.EncryptionUtils;
import com.causa.core.domain.ExternalConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sends a notification to Datadog as an alert event.
 *
 * <p>The saved {@link ExternalConfig} for Datadog stores the site address in {@code ExternalConfig.url}
 * (for example {@code https://api.datadoghq.com}) and the API key, encrypted, in {@code authConfig.apiKey}.
 * The events address is derived from the site address: a leading {@code api.} in the host becomes
 * {@code event-management-intake.} and the path is {@code /api/v2/events}. A host that does not start with
 * {@code api.} is refused, so the event is never posted to a wrong place. The application key is not used.
 *
 * <p>The API key and the address never appear in logs or in exception messages.
 *
 * @since 0.0.8
 */
@ApplicationScoped
public class DatadogNotifier implements Notifier {

    static final String PLATFORM = "DATADOG";
    static final String HEADER_API_KEY = "DD-API-KEY";

    static final String API_HOST_PREFIX = "api.";
    static final String INTAKE_HOST_PREFIX = "event-management-intake.";
    static final String EVENTS_PATH = "/api/v2/events";

    /** Limits from the Datadog events API. */
    static final int MAX_TITLE = 500;
    static final int MAX_MESSAGE = 4000;
    static final int MAX_AGGREGATION_KEY = 100;
    static final int MAX_LINK = 2048;
    static final int MAX_TAG = 200;

    private static final String ELLIPSIS = "...";

    private static final Logger LOG = Logger.getLogger(DatadogNotifier.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpSender sender;

    public DatadogNotifier() {
        this(new HttpSender());
    }

    /** Package-private constructor for testing — allows injecting a mock {@link HttpSender}. */
    DatadogNotifier(HttpSender sender) {
        this.sender = sender;
    }

    @Override
    public String platform() {
        return PLATFORM;
    }

    /**
     * Derives the events address, decrypts the API key and POSTs the event.
     *
     * @throws NotificationException if the site address or API key is missing or unusable, or the HTTP send
     *                               fails; the reason code is log-safe and never contains the address or key
     */
    @Override
    public void send(ExternalConfig config, NotificationPayload payload) {
        String eventsUrl = eventsUrl(config.getUrl());
        String apiKey = resolveApiKey(config);
        String body = buildBody(payload);
        LOG.infof("Sending Datadog notification for analysis %s", payload.diagnosticId());
        sender.postJson(eventsUrl, body, Map.of(HEADER_API_KEY, apiKey));
    }

    /**
     * Turns the saved site address into the events address.
     *
     * @throws NotificationException with reason {@code missing_site_url} when the address is empty, or
     *                               {@code invalid_site} when it cannot be parsed or its host does not start
     *                               with {@code api.}
     */
    static String eventsUrl(String siteUrl) {
        if (siteUrl == null || siteUrl.isBlank()) {
            throw new NotificationException("missing_site_url");
        }
        String host;
        try {
            // Do not retain the cause: URISyntaxException embeds the raw address in its message.
            host = new URI(siteUrl.strip()).getHost();
        } catch (Exception e) {
            throw new NotificationException("invalid_site");
        }
        if (host == null || !host.toLowerCase(Locale.ROOT).startsWith(API_HOST_PREFIX)
                || host.length() == API_HOST_PREFIX.length()) {
            throw new NotificationException("invalid_site");
        }
        return "https://" + INTAKE_HOST_PREFIX + host.substring(API_HOST_PREFIX.length()) + EVENTS_PATH;
    }

    private static String resolveApiKey(ExternalConfig config) {
        if (config.getAuthConfig() == null) {
            throw new NotificationException("missing_api_key");
        }
        String encrypted = config.getAuthConfig().apiKey();
        if (encrypted == null || encrypted.isBlank()) {
            throw new NotificationException("missing_api_key");
        }
        try {
            return EncryptionUtils.decrypt(encrypted);
        } catch (Exception e) {
            // Do not retain the cause.
            throw new NotificationException("decrypt_failed");
        }
    }

    private static String buildBody(NotificationPayload original) {
        try {
            // A link Datadog would reject is left out of the links and also out of the message text.
            NotificationPayload p = original.link() != null && original.link().length() > MAX_LINK
                    ? new NotificationPayload(original.diagnosticId(), original.title(), original.summary(),
                            original.severity(), original.workload(), original.podName(), original.namespace(),
                            original.validationResult(), null)
                    : original;

            Map<String, Object> inner = new LinkedHashMap<>();
            inner.put("status", "CRITICAL".equalsIgnoreCase(p.severity()) ? "error" : "warn");
            if (p.link() != null) {
                inner.put("links", List.of(Map.of(
                        "category", "resource",
                        "title", "Open in Causa",
                        "url", p.link())));
            }

            Map<String, Object> attributes = new LinkedHashMap<>();
            attributes.put("category", "alert");
            attributes.put("title", cut("Causa analysis ready: " + p.title(), MAX_TITLE));
            attributes.put("message", cut(p.toText(), MAX_MESSAGE));
            attributes.put("aggregation_key", cut("causa-" + p.diagnosticId(), MAX_AGGREGATION_KEY));
            attributes.put("integration_id", "custom-events");
            attributes.put("tags", List.of(
                    "source:causa",
                    cut("diagnostic_id:" + p.diagnosticId(), MAX_TAG),
                    cut("severity:" + p.severity(), MAX_TAG),
                    cut("workload:" + p.workload(), MAX_TAG),
                    cut("namespace:" + p.namespace(), MAX_TAG)));
            attributes.put("attributes", inner);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("type", "event");
            data.put("attributes", attributes);

            return MAPPER.writeValueAsString(Map.of("data", data));
        } catch (JsonProcessingException e) {
            // Should never happen for plain string maps and lists.
            throw new NotificationException("body_error", e);
        }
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
