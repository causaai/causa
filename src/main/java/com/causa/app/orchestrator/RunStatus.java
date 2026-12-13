package com.causa.app.orchestrator;

/** Final state of a workflow run. */
public enum RunStatus {
    /** Every step completed. */
    SUCCEEDED,
    /** A step failed after its retries and the run was aborted. */
    FAILED,
    /** A step's continueWhen was false: nothing to do (normal for most DEMO_2 polls). */
    NO_ACTION,
    /** Skipped before running: the same alert or recommendation is already running or handled. */
    SKIPPED_DUPLICATE
}
