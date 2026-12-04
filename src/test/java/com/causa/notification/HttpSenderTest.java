package com.causa.notification;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests for {@link HttpSender} using a small in-process HTTP server.
 *
 * <p>Because {@code HttpSender} has no address check, all tests use plain {@code localhost} URLs.
 */
@DisplayName("HttpSender")
class HttpSenderTest {

    private HttpServer server;
    private ExecutorService executor;
    private HttpSender sender;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.start();
        int port = server.getAddress().getPort();
        baseUrl = "http://localhost:" + port;
        sender = new HttpSender();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        executor.shutdownNow();
    }

    // -------------------------------------------------------------------------
    // Helper
    // -------------------------------------------------------------------------

    private void addStatusHandler(String path, int status) {
        server.createContext(path, exchange -> {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
    }

    // -------------------------------------------------------------------------
    // 2xx — success
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("2xx responses")
    class TwoXx {

        @Test
        @DisplayName("200 does not throw")
        void status200() {
            addStatusHandler("/ok", 200);
            sender.postJson(baseUrl + "/ok", "{}", Map.of());
        }

        @Test
        @DisplayName("201 does not throw")
        void status201() {
            addStatusHandler("/created", 201);
            sender.postJson(baseUrl + "/created", "{}", Map.of());
        }
    }

    // -------------------------------------------------------------------------
    // 4xx — client error
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("4xx responses")
    class FourXx {

        @Test
        @DisplayName("404 throws NotificationException with reason http_404")
        void status404() {
            addStatusHandler("/notfound", 404);
            assertThatThrownBy(() -> sender.postJson(baseUrl + "/notfound", "{}", Map.of()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("http_404"));
        }

        @Test
        @DisplayName("400 throws NotificationException with reason http_400")
        void status400() {
            addStatusHandler("/bad", 400);
            assertThatThrownBy(() -> sender.postJson(baseUrl + "/bad", "{}", Map.of()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("http_400"));
        }
    }

    // -------------------------------------------------------------------------
    // 5xx — server error
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("5xx responses")
    class FiveXx {

        @Test
        @DisplayName("500 throws NotificationException with reason http_500")
        void status500() {
            addStatusHandler("/error", 500);
            assertThatThrownBy(() -> sender.postJson(baseUrl + "/error", "{}", Map.of()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("http_500"));
        }
    }

    // -------------------------------------------------------------------------
    // Timeout — uses a 500 ms request timeout so the test stays fast
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("slow server")
    class Timeout {

        @Test
        @DisplayName("a slow reply fails with reason 'timeout'")
        void slowReply() throws IOException {
            // A handler that accepts the connection but never replies.
            server.createContext("/slow", exchange -> {
                try {
                    Thread.sleep(10_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });

            // Use a 500 ms request timeout so the test finishes in well under a second.
            HttpSender fastSender = new HttpSender(
                    HttpClient.newBuilder()
                            .connectTimeout(Duration.ofMillis(500))
                            .followRedirects(HttpClient.Redirect.NEVER)
                            .build(),
                    Duration.ofMillis(500));

            assertThatThrownBy(() -> fastSender.postJson(baseUrl + "/slow", "{}", Map.of()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("timeout"));
        }
    }

    // -------------------------------------------------------------------------
    // 302 redirect — not followed
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("3xx redirect")
    class Redirect {

        @Test
        @DisplayName("302 is not followed and throws NotificationException with reason http_302")
        void status302() {
            // The redirect target also exists so the test proves it was not followed.
            addStatusHandler("/target", 200);
            server.createContext("/redirect", exchange -> {
                exchange.getResponseHeaders().add("Location", baseUrl + "/target");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });

            assertThatThrownBy(() -> sender.postJson(baseUrl + "/redirect", "{}", Map.of()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("http_302"));
        }
    }

    // -------------------------------------------------------------------------
    // Invalid URL — wrapped in NotificationException
    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("invalid URL")
    class InvalidUrl {

        @Test
        @DisplayName("malformed URL throws NotificationException with reason invalid_url")
        void malformedUrl() {
            assertThatThrownBy(() -> sender.postJson("http://bad url with spaces", "{}", Map.of()))
                    .isInstanceOf(NotificationException.class)
                    .satisfies(e -> assertThat(((NotificationException) e).reason()).isEqualTo("invalid_url"));
        }
    }

    // -------------------------------------------------------------------------
    // Headers are forwarded
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("additional headers are sent to the server")
    void headersForwarded() {
        String[] receivedHeader = {null};
        server.createContext("/headers", exchange -> {
            receivedHeader[0] = exchange.getRequestHeaders().getFirst("X-Test-Header");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });

        sender.postJson(baseUrl + "/headers", "{}", Map.of("X-Test-Header", "hello"));

        assertThat(receivedHeader[0]).isEqualTo("hello");
    }
}
