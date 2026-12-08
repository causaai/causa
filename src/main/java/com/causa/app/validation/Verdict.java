package com.causa.app.validation;

public enum Verdict {
    /** Every required rule holds and the weighted score reached the "supported" threshold. */
    VERIFIED,
    /** No rule failed outright, but the weighted score is only between the "partial" and "supported" thresholds. */
    PARTIAL,
    /** An exclusion rule matched: the output (or the trace) shows something that must not be there. */
    CONTRADICTED,
    /** A required rule failed, or the score is below the "partial" threshold. */
    UNSUPPORTED,
    /** A required rule has no evidence at all (e.g. the tool was never called). Absence is not contradiction. */
    INCONCLUSIVE
}
