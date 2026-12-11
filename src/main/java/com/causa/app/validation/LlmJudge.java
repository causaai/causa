package com.causa.app.validation;

/**
 * Calls an LLM to evaluate a semantic validation check.
 * Returns the LLM's response text, which is then compared against the rule's expected value.
 */
@FunctionalInterface
public interface LlmJudge {

    String evaluate(String prompt);

    /** No-op judge for agents without LLM validation or for testing. */
    LlmJudge NONE = prompt -> "";
}
