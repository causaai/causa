---
name: issue-triage
description: Read an issue / RCA critically, separating observed signals from hypotheses and classifying suggested fixes as temporary or permanent.
---

# Issue triage

## Reading the issue
- `github__issue_read` with `method: "get"`, `owner`, `repo`, `issue_number`. The body may contain a fenced
  diagnosis JSON block (e.g. "Causa Diag Analysis JSON"): `id` (the diag id), `diagnosis.root_cause`,
  `diagnosis.evidences`, `diagnosis.validation_evidences`, `diagnosis.supporting_logs`, `diagnosis.recommendations[]`.
- If comments might add facts (e.g. "this was already fixed"), `method: "get_comments"` is allowed. Skip it otherwise.

## How to read an RCA
The RCA was produced from logs, metrics, events, JFR and pod state, **without the source code or the repository's
configuration**. Split it into four parts:

0. **Final symptom**: the outcome that must stop (e.g. OOM kill / possible OOM kill, restart loop, latency, error
   rate). It drives the symptom pass, which looks beyond the RCA's explanation. Also note the affected workload's
   identifiers (namespace, workload, container, limits) so you can match deployment files to it.
1. **Observed signals** (facts, high weight): exact log messages and logger names, counts per occurrence, timing and
   cadence (e.g. "every N seconds"), thread names, error codes, resource limits/requests, restart counts.
   Quote them exactly; they are what the code must reproduce.
2. **Hypotheses** (low weight until confirmed): the stated root cause, the suspected layer or component, causal
   chains ("X leads to memory exhaustion leads to restarts"). Note which parts are marked weak or unconfirmed.
3. **Suggested fixes**, each classified:
   - **permanent**: changes the code or configuration that causes the problem
   - **temporary**: reduces impact without removing the cause (more resources, bigger pools, longer timeouts, restarts)
   - **not in repo**: actions on a live system (kubectl, dashboards, monitoring). Describe these in the PR only.
   A suggestion may name the wrong place. Keep the intent, verify the location in the code.

## Actionable when
- It describes a concrete malfunction, AND
- it contains at least one observable signal you can trace in code or configuration.
Not actionable: empty or vague, feature requests without detail, or closed as resolved.
Moderate RCA confidence is fine. You verify against the code.
