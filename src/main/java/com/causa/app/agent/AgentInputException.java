package com.causa.app.agent;

import java.util.List;

/** The caller's input does not match the agent's input schema. */
public class AgentInputException extends RuntimeException {
    private final List<String> errors;

    public AgentInputException(List<String> errors) {
        super("Input does not match the agent's input schema: " + String.join("; ", errors));
        this.errors = errors;
    }

    public List<String> errors() {
        return errors;
    }
}
