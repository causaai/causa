package com.causa.orchestrator.client;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.orchestrator.config.OrchestratorConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

/** Calls {@code POST <agent url>/agent/invoke} on the agent's Service. */
@ApplicationScoped
public class HttpAgentClient implements AgentClient {

    private static final Logger LOG = Logger.getLogger(HttpAgentClient.class);

    private final OrchestratorConfig config;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Inject
    public HttpAgentClient(OrchestratorConfig config, ObjectMapper json) {
        this.config = config;
        this.json = json;
    }

    @Override
    public AgentResult invoke(String agentName, AgentRequest request) {
        OrchestratorConfig.AgentEndpoint endpoint = config.agents().get(agentName);
        if (endpoint == null) {
            return failed(request, agentName, "No endpoint configured for agent");
        }
        try {
            HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(endpoint.url() + "/agent/invoke"))
                    .timeout(Duration.ofSeconds(endpoint.timeoutSec()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(request)))
                    .build();
            HttpResponse<String> response = http.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            // Agents return an AgentResult body on errors too, so parse it whatever the status is.
            return json.readValue(response.body(), AgentResult.class);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failed(request, agentName, "Interrupted");
        } catch (IOException | RuntimeException e) {
            LOG.errorf(e, "Call to agent '%s' failed", agentName);
            return failed(request, agentName, "Agent call failed");
        }
    }

    private static AgentResult failed(AgentRequest request, String agentName, String error) {
        Instant now = Instant.now();
        return AgentResult.builder()
                .id(request.id())
                .correlationId(request.correlationId())
                .agentName(agentName)
                .operation(request.operation())
                .status(AgentResult.Status.FAILED)
                .error(error)
                .startedAt(now)
                .finishedAt(now)
                .build();
    }
}
