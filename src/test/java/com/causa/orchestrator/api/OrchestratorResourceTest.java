package com.causa.orchestrator.api;

import com.causa.agent.contract.AgentResult;
import com.causa.orchestrator.Orchestrator;
import com.causa.orchestrator.config.OrchestratorConfig;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrchestratorResourceTest {

    private final Orchestrator orchestrator = mock(Orchestrator.class);

    private static OrchestratorConfig config(boolean enabled, String... agents) {
        Map<String, OrchestratorConfig.AgentEndpoint> endpoints = new java.util.HashMap<>();
        for (String name : agents) {
            endpoints.put(name, new OrchestratorConfig.AgentEndpoint() {
                @Override
                public String url() {
                    return "http://127.0.0.1:1";
                }

                @Override
                public int timeoutSec() {
                    return 1;
                }
            });
        }
        return new OrchestratorConfig() {
            @Override
            public boolean enabled() {
                return enabled;
            }

            @Override
            public Map<String, AgentEndpoint> agents() {
                return endpoints;
            }
        };
    }

    @Test
    void disabledOrchestratorAnswers503AndRunsNothing() {
        OrchestratorResource resource = new OrchestratorResource(config(false, "diagnosis"), orchestrator);

        Response response = resource.run("diagnosis", Map.of());

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getEntity()).isEqualTo(Map.of("error", "Orchestrator is not enabled"));
        verify(orchestrator, never()).run(any(), any(), any());
    }

    @Test
    void unknownAgentAnswers404AndRunsNothing() {
        OrchestratorResource resource = new OrchestratorResource(config(true, "diagnosis"), orchestrator);

        Response response = resource.run("scm", Map.of());

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getEntity()).isEqualTo(Map.of("error", "Unknown agent"));
        verify(orchestrator, never()).run(any(), any(), any());
    }

    @Test
    void knownAgentIsRunWithTheBodyAsInputAndItsResultIsReturned() {
        Map<String, Object> input = Map.of("namespace", "shop");
        AgentResult result = AgentResult.builder().status(AgentResult.Status.SUCCEEDED).agentName("diagnosis").build();
        when(orchestrator.run(eq("diagnosis"), eq(input), any())).thenReturn(result);
        OrchestratorResource resource = new OrchestratorResource(config(true, "diagnosis"), orchestrator);

        Response response = resource.run("diagnosis", input);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getEntity()).isSameAs(result);
    }

    @Test
    void aFailedAgentResultIsStillReturnedAs200() {
        AgentResult failed = AgentResult.builder().status(AgentResult.Status.FAILED).error("Agent call failed").build();
        when(orchestrator.run(any(), any(), any())).thenReturn(failed);
        OrchestratorResource resource = new OrchestratorResource(config(true, "diagnosis"), orchestrator);

        Response response = resource.run("diagnosis", null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(((AgentResult) response.getEntity()).status()).isEqualTo(AgentResult.Status.FAILED);
    }
}
