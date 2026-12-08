package com.causa.agent.api;

import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentInvokeResourceTest {

    private AgentInvokeResource resource;

    @BeforeEach
    void setUp() {
        resource = new AgentInvokeResource();
    }

    @Test
    void shouldReturnBadRequestWhenRequestIsNull() {
        Response response = resource.invoke(null);

        assertThat(response.getStatus()).isEqualTo(Response.Status.BAD_REQUEST.getStatusCode());
        assertThat(response.getEntity()).isInstanceOf(AgentResult.class);

        AgentResult result = (AgentResult) response.getEntity();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(result.error()).isEqualTo("Missing agent request payload");
    }

    @Test
    void shouldSuccessfullyInvokeAgentWithValidRequest() {
        AgentRequest request = AgentRequest.builder()
                .id("req-123")
                .correlationId("corr-456")
                .agentName("diagnosis")
                .operation("run")
                .input(Map.of("alertName", "OOMKilled", "namespace", "default"))
                .build();

        Response response = resource.invoke(request);

        assertThat(response.getStatus()).isEqualTo(Response.Status.OK.getStatusCode());
        assertThat(response.getEntity()).isInstanceOf(AgentResult.class);

        AgentResult result = (AgentResult) response.getEntity();
        assertThat(result.id()).isEqualTo("req-123");
        assertThat(result.correlationId()).isEqualTo("corr-456");
        assertThat(result.agentName()).isEqualTo("diagnosis");
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.output()).containsEntry("alertName", "OOMKilled");
    }

    @Test
    void shouldFallbackToDefaultAgentNameWhenNull() {
        AgentRequest request = AgentRequest.builder()
                .id("req-789")
                .operation("run")
                .input(Map.of("key", "value"))
                .build();

        Response response = resource.invoke(request);

        assertThat(response.getStatus()).isEqualTo(Response.Status.OK.getStatusCode());
        AgentResult result = (AgentResult) response.getEntity();
        assertThat(result.agentName()).isEqualTo("diagnosis");
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
    }
}
