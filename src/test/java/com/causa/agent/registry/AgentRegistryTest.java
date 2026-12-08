package com.causa.agent.registry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRegistryTest {

    private AgentRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new AgentRegistry();
    }

    @Test
    void shouldRegisterAndRetrieveAgent() {
        Agent agent = new Agent("causa/v1", "Agent",
                new Agent.Metadata("diagnosis", "Diagnoses runtime issues"),
                Agent.Spec.empty());

        registry.register(agent);

        assertThat(registry.has("diagnosis")).isTrue();
        assertThat(registry.get("diagnosis")).isPresent().contains(agent);
        assertThat(registry.size()).isEqualTo(1);
        assertThat(registry.list()).containsExactly(agent);
    }

    @Test
    void shouldReturnEmptyWhenAgentNotFound() {
        assertThat(registry.has("nonexistent")).isFalse();
        assertThat(registry.get("nonexistent")).isEmpty();
        assertThat(registry.get(null)).isEmpty();
        assertThat(registry.get("")).isEmpty();
    }

    @Test
    void shouldRejectNullOrBlankAgent() {
        assertThatThrownBy(() -> registry.register(null))
                .isInstanceOf(NullPointerException.class);

        Agent blankAgent = new Agent("causa/v1", "Agent",
                new Agent.Metadata("", "Empty name"),
                Agent.Spec.empty());

        assertThatThrownBy(() -> registry.register(blankAgent))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Agent name must not be blank");
    }

    @Test
    void shouldOverwriteExistingAgentOnReRegistration() {
        Agent v1 = new Agent("causa/v1", "Agent",
                new Agent.Metadata("diagnosis", "Version 1"),
                Agent.Spec.empty());
        Agent v2 = new Agent("causa/v1", "Agent",
                new Agent.Metadata("diagnosis", "Version 2"),
                Agent.Spec.empty());

        registry.register(v1);
        registry.register(v2);

        assertThat(registry.size()).isEqualTo(1);
        assertThat(registry.get("diagnosis")).isPresent().contains(v2);
    }

    @Test
    void shouldClearAllAgents() {
        registry.register(new Agent("causa/v1", "Agent", new Agent.Metadata("a1", "Agent 1"), Agent.Spec.empty()));
        registry.register(new Agent("causa/v1", "Agent", new Agent.Metadata("a2", "Agent 2"), Agent.Spec.empty()));

        assertThat(registry.size()).isEqualTo(2);

        registry.clear();

        assertThat(registry.size()).isEqualTo(0);
        assertThat(registry.list()).isEmpty();
    }
}
