---
name: issue-triage
description: Decide whether a GitHub issue / RCA is actionable, extract the diag id, root cause and suggested fixes, and judge the suggestions.
---

# Issue triage

## Reading the issue
- `github__issue_read` with `method: "get"`, `owner`, `repo`, `issue_number`. The body may contain a fenced
  "Causa Diag Analysis JSON" block. Use it: `id` (the diag id, `diag_...`), `diagnosis.root_cause`,
  `diagnosis.evidences`, `diagnosis.supporting_logs`, `diagnosis.recommendations[]`
  (`solution_type`, `solution_title`, `solution_description`).
- If comments might add facts (e.g. "this was already fixed"), `method: "get_comments"` is allowed. Skip it otherwise.

## Actionable when
- It describes a concrete malfunction (error, leak, crash, wrong result), AND
- it gives at least one locator: a log message, exception, class/package/endpoint name, config key, or a
  clear functional description you can map to code.
Not actionable: empty or vague ("app is slow"), feature requests without detail, or the issue is closed as resolved.
An RCA with moderate confidence is still actionable. You verify it against the code later.

## Judging suggested fixes
| Verdict | Meaning | Examples |
|---|---|---|
| `APPLIED` | You implement it (or its code-level equivalent) | close JDBC resources, fix null check |
| `MITIGATION_ONLY` | Reduces impact, does not fix the cause | raise memory limit, add restarts, scale out, monitoring |
| `NOT_APPLICABLE` | Out of scope for a code change in this repo | cluster/infra changes, kubectl patches |
| `INCORRECT` | Contradicted by the code | suggests a class that does not exist |

Prefer fixing the root cause in code. Operational recommendations go in the assessment, not in the commit, unless
the repo itself holds that config and the issue's root cause is that config.

## Signals → where to look (examples)
- "JDBC resources leaked: N ResultSet(s) and N Statement(s)" (Agroal) → code using `Connection`, `Statement`,
  `PreparedStatement`, `ResultSet` without try-with-resources; typically `repository/`, `dao/`, `service/`.
  Periodic cadence (every N seconds) → also check `@Scheduled` methods and load generators.
- `OutOfMemoryError` / growing heap → unbounded caches, static collections, unclosed streams.
- `NullPointerException at X.y(X.java:NN)` → that class and line.
