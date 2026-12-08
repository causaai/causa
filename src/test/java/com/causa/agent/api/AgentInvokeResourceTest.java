package com.causa.agent.api;

import com.causa.agent.AgentFactory;
import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import com.causa.agent.registry.Agent;
import com.causa.agent.registry.AgentRegistry;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentInvokeResourceTest {

    private AgentRegistry registry;
    private AgentFactory factory;
    private AgentInvokeResource resource;

    @BeforeEach
    void setUp() {
        registry = new AgentRegistry();
        factory = new AgentFactory(registry);
        resource = new AgentInvokeResource(factory);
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

    @Test
    void shouldInvokeRegisteredCustomAgent() {
        Agent customAgent = new Agent(
                "causa/v1",
                "Agent",
                new Agent.Metadata("scm", "SCM Pull Request Agent"),
                new Agent.Spec(
                        new Agent.Prompts("prompts/scm.md", "prompts/scm_task.md"),
                        new Agent.LlmConfig("platform-default", 0.2, 2048),
                        Collections.emptyList(),
                        Collections.emptyList(),
                        List.of("github-pr-authoring"),
                        Collections.emptyList(),
                        new Agent.ValidationConfig(true, false, "WEIGHTED_AVERAGE"),
                        List.of("propose_pr"),
                        new Agent.SchemaRef("schemas/scm_in.json"),
                        new Agent.SchemaRef("schemas/scm_out.json"),
                        new Agent.Limits(120, 10)
                )
        );
        registry.register(customAgent);

        AgentRequest request = AgentRequest.builder()
                .id("req-scm-1")
                .agentName("scm")
                .operation("propose_pr")
                .input(Map.of("issueKey", "PROJ-101"))
                .build();

        Response response = resource.invoke(request);

        assertThat(response.getStatus()).isEqualTo(Response.Status.OK.getStatusCode());
        AgentResult result = (AgentResult) response.getEntity();
        assertThat(result.agentName()).isEqualTo("scm");
        assertThat(result.operation()).isEqualTo("propose_pr");
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.output()).containsEntry("issueKey", "PROJ-101");
    }
}
