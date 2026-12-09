package com.causa.orchestrator.client;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.orchestrator.config.OrchestratorConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class HttpAgentClientTest {

    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static AgentRequest request() {
        return new AgentRequest("r1", "c1", "diagnosis", "run", Map.of("workload", "cart"), null);
    }

    /** Starts a loopback agent that replies with the given status and body, and records what it received. */
    private String start(int status, String body, AtomicReference<String> receivedBody, AtomicReference<String> receivedPath,
                         AtomicReference<String> receivedContentType) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            receivedPath.set(exchange.getRequestURI().getPath());
            receivedContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private String start(int status, String body) throws IOException {
        return start(status, body, new AtomicReference<>(), new AtomicReference<>(), new AtomicReference<>());
    }

    private static HttpAgentClient client(Map<String, String> urls, int timeoutSec) {
        Map<String, OrchestratorConfig.AgentEndpoint> endpoints = new HashMap<>();
        urls.forEach((name, url) -> endpoints.put(name, new OrchestratorConfig.AgentEndpoint() {
            @Override
            public String url() {
                return url;
            }

            @Override
            public int timeoutSec() {
                return timeoutSec;
            }
        }));
        OrchestratorConfig config = new OrchestratorConfig() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public Map<String, AgentEndpoint> agents() {
                return endpoints;
            }
        };
        return new HttpAgentClient(config, JSON);
    }

    @Test
    void postsTheRequestAsJsonToTheAgentInvokePathAndReturnsTheResult() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        String reply = JSON.writeValueAsString(AgentResult.builder().id("r1").correlationId("c1").agentName("diagnosis")
                .operation("run").status(AgentResult.Status.SUCCEEDED).output(Map.of("result", "{}")).build());
        String url = start(200, reply, body, path, contentType);

        AgentResult result = client(Map.of("diagnosis", url), 5).invoke("diagnosis", request());

        assertThat(path.get()).isEqualTo("/agent/invoke");
        assertThat(contentType.get()).isEqualTo("application/json");
        JsonNode sent = JSON.readTree(body.get());
        assertThat(sent.get("id").asText()).isEqualTo("r1");
        assertThat(sent.get("correlationId").asText()).isEqualTo("c1");
        assertThat(sent.get("input").get("workload").asText()).isEqualTo("cart");
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.output()).containsEntry("result", "{}");
    }

    @Test
    void anErrorStatusWithAnAgentResultBodyIsReturnedAsTheResult() throws Exception {
        String reply = JSON.writeValueAsString(AgentResult.builder()
                .status(AgentResult.Status.FAILED).error("Request is for a different agent").build());
        String url = start(400, reply);

        AgentResult result = client(Map.of("diagnosis", url), 5).invoke("diagnosis", request());

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(result.error()).isEqualTo("Request is for a different agent");
    }

    @Test
    void unconfiguredAgentFailsWithoutAnyCall() {
        AgentResult result = client(Map.of(), 5).invoke("diagnosis", request());

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(result.error()).isEqualTo("No endpoint configured for agent");
        assertThat(result.agentName()).isEqualTo("diagnosis");
        assertThat(result.id()).isEqualTo("r1");
        assertThat(result.correlationId()).isEqualTo("c1");
    }

    @Test
    void aBodyThatIsNotAnAgentResultBecomesAGenericFailure() throws Exception {
        String url = start(502, "<html>bad gateway</html>");

        AgentResult result = client(Map.of("diagnosis", url), 5).invoke("diagnosis", request());

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(result.error()).isEqualTo("Agent call failed");
        assertThat(result.error()).doesNotContain("html");
    }

    @Test
    void anUnreachableAgentBecomesAGenericFailureWithoutLeakingTheAddress() throws Exception {
        String url = start(200, "{}");
        server.stop(0);
        server = null;

        AgentResult result = client(Map.of("diagnosis", url), 2).invoke("diagnosis", request());

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(result.error()).isEqualTo("Agent call failed");
        assertThat(result.error()).doesNotContain("127.0.0.1");
    }

    @Test
    void aSlowAgentIsCutOffAtTheConfiguredTimeout() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();

        long begin = System.nanoTime();
        AgentResult result = client(Map.of("diagnosis", url), 1).invoke("diagnosis", request());
        long elapsedMs = (System.nanoTime() - begin) / 1_000_000;

        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(elapsedMs).isLessThan(4_000);
    }
}
