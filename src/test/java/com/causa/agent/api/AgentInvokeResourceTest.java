package com.causa.agent.api;

import com.causa.agent.AgentRuntime;
import com.causa.agent.contract.AgentRequest;
import com.causa.agent.contract.AgentResult;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentInvokeResourceTest {

    private final AgentRuntime runtime = mock(AgentRuntime.class);
    private final AgentInvokeResource resource = new AgentInvokeResource(runtime);

    private static AgentRequest request(String agentName) {
        return new AgentRequest("r1", "c1", agentName, "run", Map.of(), null);
    }

    private static AgentResult error(Response response) {
        return (AgentResult) response.getEntity();
    }

    @Test
    void nullBodyIsABadRequest() {
        Response response = resource.invoke(null);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(error(response).status()).isEqualTo(AgentResult.Status.FAILED);
        assertThat(error(response).error()).isEqualTo("Request body is required");
        verify(runtime, never()).run(any());
    }

    @Test
    void noAgentInThisContainerIsServiceUnavailable() {
        when(runtime.agentName()).thenReturn(Optional.empty());

        Response response = resource.invoke(request("diag"));

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(error(response).error()).isEqualTo("No agent is running in this container");
        verify(runtime, never()).run(any());
    }

    @Test
    void requestForAnotherAgentIsRejectedBeforeRunning() {
        when(runtime.agentName()).thenReturn(Optional.of("diag"));

        Response response = resource.invoke(request("scm"));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(error(response).error()).isEqualTo("Request is for a different agent");
        verify(runtime, never()).run(any());
    }

    @Test
    void requestWithoutAgentNameRunsTheLocalAgent() {
        AgentResult ok = AgentResult.builder().status(AgentResult.Status.SUCCEEDED).startedAt(Instant.now()).build();
        when(runtime.agentName()).thenReturn(Optional.of("diag"));
        when(runtime.run(any())).thenReturn(ok);

        Response response = resource.invoke(request(null));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getEntity()).isSameAs(ok);
    }

    @Test
    void matchingRequestIsPassedToTheRuntime() {
        AgentRequest request = request("diag");
        AgentResult ok = AgentResult.builder().status(AgentResult.Status.SUCCEEDED).build();
        when(runtime.agentName()).thenReturn(Optional.of("diag"));
        when(runtime.run(request)).thenReturn(ok);

        Response response = resource.invoke(request);

        assertThat(response.getStatus()).isEqualTo(200);
        verify(runtime).run(request);
    }

    @Test
    void aFailedRunIsStillReturnedWithStatus200SoTheCallerReadsTheResult() {
        AgentResult failed = AgentResult.builder().status(AgentResult.Status.TIMED_OUT).error("Agent exceeded timeout").build();
        when(runtime.agentName()).thenReturn(Optional.of("diag"));
        when(runtime.run(any())).thenReturn(failed);

        Response response = resource.invoke(request("diag"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(((AgentResult) response.getEntity()).status()).isEqualTo(AgentResult.Status.TIMED_OUT);
    }
}
