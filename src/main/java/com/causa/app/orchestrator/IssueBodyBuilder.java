package com.causa.app.orchestrator;

import jakarta.enterprise.context.ApplicationScoped;

/** Builds the issue title and body from the diagnosis with a fixed template (no LLM). */
@ApplicationScoped
public class IssueBodyBuilder {

    /** Longest diagnosis excerpt put into an issue body. */
    static final int MAX_DIAGNOSIS_CHARS = 20_000;

    public record Issue(String title, String body) {}

    public Issue build(HandoffBag bag, String fingerprint) {
        boolean performance = bag.has(HandoffBag.PERFORMANCE_DIAGNOSIS_JSON);
        String diagnosis = bag.text(performance ? HandoffBag.PERFORMANCE_DIAGNOSIS_JSON : HandoffBag.DIAGNOSIS_JSON);
        String workload = bag.has(HandoffBag.TARGET_WORKLOAD) ? bag.text(HandoffBag.TARGET_WORKLOAD) : "unspecified workload";
        String kind = performance ? "Configuration optimization" : "Diagnosis";

        StringBuilder body = new StringBuilder();
        body.append("## ").append(kind).append("\n\n");
        body.append("- Workload: ").append(workload).append('\n');
        if (bag.has(HandoffBag.CORRELATION_ID)) {
            body.append("- Correlation id: ").append(bag.text(HandoffBag.CORRELATION_ID)).append('\n');
        }
        body.append("\n### ").append(performance ? "Performance diagnosis" : "Diagnosis").append("\n\n```json\n");
        body.append(diagnosis.length() > MAX_DIAGNOSIS_CHARS
                ? diagnosis.substring(0, MAX_DIAGNOSIS_CHARS) + "\n... (truncated)"
                : diagnosis);
        body.append("\n```\n\n");
        body.append("_Opened automatically by the Causa orchestrator._\n");
        body.append("<!-- causa-fingerprint: ").append(fingerprint).append(" -->\n");
        return new Issue("[Causa] " + kind + ": " + workload, body.toString());
    }
}
