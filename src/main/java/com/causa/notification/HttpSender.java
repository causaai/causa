package com.causa.notification;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.jboss.logging.Logger;

/**
 * Sends a single JSON POST request over HTTP/HTTPS.
 *
 * <p>This is a plain class with no CDI; callers create or inject it. It has no knowledge of any
 * specific platform and does no address checking.
 *
 * <ul>
 *   <li>Timeout: 10 seconds (connect + read combined).</li>
 *   <li>Redirects: never followed. A 3xx response is treated as a failure.</li>
 *   <li>Success: any 2xx status code.</li>
 *   <li>Failure: any non-2xx status throws {@link NotificationException} with reason
 *       {@code http_NNN} (e.g. {@code http_404}). A timeout throws with reason
 *       {@code timeout}.</li>
 * </ul>
 *
 * @since 0.0.8
 */
public class HttpSender {

    private static final Logger LOG = Logger.getLogger(HttpSender.class);

    static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient client;
    private final Duration requestTimeout;

    /** Creates an {@code HttpSender} with the default 10 s timeout and no redirect following. */
    public HttpSender() {
        this(HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build(), TIMEOUT);
    }

    /** Package-private constructor for testing — allows injecting a custom {@link HttpClient}. */
    HttpSender(HttpClient client) {
        this(client, TIMEOUT);
    }

    /** Package-private constructor for testing — allows injecting a custom client and request timeout. */
    HttpSender(HttpClient client, Duration requestTimeout) {
        this.client = client;
        this.requestTimeout = requestTimeout;
    }

    /**
     * Sends a JSON POST to the given URL.
     *
     * @param url     the target URL; not validated here
     * @param body    the JSON request body
     * @param headers additional headers to include (may be empty, must not be null)
     * @throws NotificationException with reason {@code timeout} when the request times out, or
     *                               {@code http_NNN} when the server responds with a non-2xx status
     */
    public void postJson(String url, String body, Map<String, String> headers) {
        // Parse the URI first so a bad URL is reported as invalid_url, not confused with a
        // header error. URI.create() embeds the raw URL in its message — do not retain the cause.
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new NotificationException("invalid_url");
        }

        HttpRequest.Builder requestBuilder;
        try {
            requestBuilder = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json");
            if (headers != null) {
                headers.forEach(requestBuilder::header);
            }
        } catch (IllegalArgumentException e) {
            throw new NotificationException("invalid_header", e);
        }

        HttpResponse<Void> response;
        try {
            HttpRequest request = requestBuilder
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            response = client.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (java.net.http.HttpTimeoutException e) {
            throw new NotificationException("timeout", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NotificationException("interrupted", e);
        } catch (Exception e) {
            // Log for diagnosis — cause type and message are safe (network errors, no URL).
            // Do not retain the cause in the exception — it may contain the webhook host.
            LOG.warnf("Notification send failed [reason=send_error]: %s: %s",
                    e.getClass().getSimpleName(), e.getMessage());
            throw new NotificationException("send_error");
        }

        int status = response.statusCode();
        if (status < 200 || status > 299) {
            LOG.warnf("Notification send failed [reason=http_%d]", status);
            throw new NotificationException("http_" + status);
        }
    }
}
