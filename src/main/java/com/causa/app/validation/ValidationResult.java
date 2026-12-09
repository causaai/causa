package com.causa.app.validation;

import java.util.ArrayList;
import java.util.List;

/** The outcome of running an agent's rulesets over one answer. Returned with the agent result. */
public record ValidationResult(Verdict verdict, double score, String action, List<RuleResult> rules) {

    /**
     * One rule's outcome. status is "passed", "failed" (the evidence exists but does not match),
     * "no_evidence" (nothing in the trace to judge by) or "violated" (an exclusion rule matched).
     */
    public record RuleResult(String ruleset, String rule, String kind, String status, String detail) {}

    /** True when the gate says this verdict must not be returned as a successful result. */
    public boolean blocked() {
        return "block".equals(action);
    }

    /** Human-readable lines for the rules that did not pass; used for the model's correction and for 422 details. */
    public List<String> problems() {
        List<String> out = new ArrayList<>();
        out.add("ruleset verdict " + verdict + " (score " + String.format("%.2f", score) + ")");
        for (RuleResult r : rules) {
            if (!r.status().equals("passed")) {
                out.add("[" + r.ruleset() + "] rule '" + r.rule() + "' (" + r.kind() + ") " + r.status() + ": " + r.detail());
            }
        }
        return out;
    }
}
