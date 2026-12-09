package com.causa.app.agent;

import java.util.List;

/** The model never produced output matching the output schema or the validation rulesets, even after retries. */
public class AgentOutputException extends RuntimeException {
    private final List<String> errors;
    private final String lastRaw;

    public AgentOutputException(List<String> errors, String lastRaw) {
        this("Model output does not match the output schema: " + String.join("; ", errors), errors, lastRaw);
    }

    public AgentOutputException(String message, List<String> errors, String lastRaw) {
        super(message);
        this.errors = errors;
        this.lastRaw = lastRaw;
    }

    public List<String> errors() {
        return errors;
    }

    public String lastRaw() {
        return lastRaw;
    }
}
