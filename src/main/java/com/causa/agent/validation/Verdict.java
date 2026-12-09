package com.causa.agent.validation;

/**
 * Outcome of one validation check, and of the validation as a whole.
 */
public enum Verdict {

    /** The check ran and the answer is acceptable. */
    VERIFIED,

    /** The check ran and the answer is not acceptable. */
    REJECTED,

    /** The check did not run, because it is switched off in agent.yaml or not implemented yet. */
    SKIPPED
}
