package com.causa.agent;

import com.causa.agent.registry.Agent;
import com.causa.agent.registry.AgentRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentFactoryTest {

    private AgentRegistry registry;
    private AgentFactory factory;

    @BeforeEach
    void setUp() {
        registry = new AgentRegistry();
        factory = new AgentFactory(registry);
    }

    @Test
    void shouldCreateRunnableAgentFromExplicitDefinition() {
        Agent agent = new Agent("causa/v1", "Agent",
                new Agent.Metadata("diagnosis", "Diagnoses runtime issues"),
                Agent.Spec.empty());

        RunnableAgent runner = factory.create(agent);

        assertThat(runner).isNotNull();
        assertThat(runner.getName()).isEqualTo("diagnosis");
        assertThat(runner.getDefinition()).isEqualTo(agent);
    }

    @Test
    void shouldCreateRunnableAgentFromRegisteredName() {
        Agent agent = new Agent("causa/v1", "Agent",
                new Agent.Metadata("scm", "SCM agent"),
                Agent.Spec.empty());
        registry.register(agent);

        RunnableAgent runner = factory.create("scm");

        assertThat(runner).isNotNull();
        assertThat(runner.getName()).isEqualTo("scm");
    }

    @Test
    void shouldThrowWhenCreatingUnregisteredAgentByName() {
        assertThatThrownBy(() -> factory.create("unknown-agent"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No agent registered with name: 'unknown-agent'");
    }

    @Test
    void shouldCreateRegisteredAgentOrDefaultWhenUnregistered() {
        Agent registeredAgent = new Agent("causa/v1", "Agent",
                new Agent.Metadata("custom", "Custom agent"),
                Agent.Spec.empty());
        registry.register(registeredAgent);

        RunnableAgent customRunner = factory.createOrDefault("custom");
        assertThat(customRunner.getName()).isEqualTo("custom");

        RunnableAgent defaultDiagnosisRunner = factory.createOrDefault(null);
        assertThat(defaultDiagnosisRunner.getName()).isEqualTo("diagnosis");

        RunnableAgent fallbackRunner = factory.createOrDefault("unregistered");
        assertThat(fallbackRunner.getName()).isEqualTo("unregistered");
    }
}
