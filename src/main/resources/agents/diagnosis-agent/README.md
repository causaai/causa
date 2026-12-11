# Diagnosis agent

Diagnoses a Java pod memory alert (OOM kill, GC pressure) and returns a root cause analysis. The behaviour is ported from Causa's diagnosis flow; only the input and output contracts are new. The agent has no Java: causa-app loads this folder (`AgentRegistry`) and runs it.

```text
agent.yaml                      spec: LLM, MCP allowlist, limits, validation gate
prompts/system.md               role, rules, signals, anomaly classification, solutions   (from rca-prompt-template.yml)
prompts/task.md                 the alert as {{variables}} and the output instructions
skills/kubernetes-diagnostics/  how to fetch and read pod status, events, logs
skills/prometheus-diagnostics/  how to fetch and read memory metrics
skills/async-profiler-diagnostics/  how to fetch and read Jafra data (JVM stats, JFR, flame graph)
schemas/input.schema.json       enriched alert from the orchestrator
schemas/output.schema.json      root cause analysis (+ validation report)
rulesets/diagnosis-evidence.yml evidence checks run by the validation engine
rulesets/reference/             Causa's oom-killed.yml and gc-pause.yml, NOT loaded (see below)
evals/                          2 recorded cases: input, trace, scripted LLM turns, expected verdict
```

## How it maps to Causa

| Causa | This agent |
|---|---|
| `McpRegistry.collectContext` pre-collects 13 tool results and builds `{{context}}` | The LLM calls the same tools itself. The call steps and arguments are in the three skills. |
| `mcp-developer-default.json` tools (`pods_get`, `events_list`, `pods_log`, `query`, `range_query`, 7 async-profiler tools) | `mcp.allow_tools` in `agent.yaml`, read-only, default deny |
| `rca-prompt-template.yml` (signals, classification, 3 solutions, JSON format) | `prompts/system.md` and `prompts/task.md` |
| `skills/*/SKILL.md` | `skills/*/SKILL.md`, with a "How to collect" section added |
| `RootCauseAnalysis` record | `schemas/output.schema.json` (same field names) |
| `Alert` / `WorkloadInfo` | `schemas/input.schema.json` (flat, one field per prompt variable) |
| `RcaValidator`, `rulesets/*.yml` | `rulesets/diagnosis-evidence.yml` (see below) |
| Kruize, Quarkus, Cryostat, Instana, JMX, filesystem | Not included. Not part of the Demo 1 MCP set. |

## What the orchestrator does
1. Receives the Prometheus alert, filters it, builds the input (`schemas/input.schema.json`) and runs the agent (`POST /api/agents/diagnosis-agent/run`).
2. Reads `output.validation.verdict` / `action`. Open the GitHub issue unless the action is `block`; label it for review when it is `draft`.
3. Passes the diagnosis and the issue to the SCM agent.

## Sample request and response
`evals/live-oom-killed/input.json` is a request and `evals/live-oom-killed/output.json` is the full, unedited response of a live run on the `kind-causa-rca` cluster (pod `quarkus-perf`, OOMKilled). Only the long tool results in `toolCalls[].result` are shortened. Read `output.validation`.

The response is laid out like Causa's `GET /api/v1/diagnostics/{id}`, so a result always says which alert it belongs to:

| Field | Value |
|---|---|
| `status` | `COMPLETED` (a failed run returns 400, 422 or 502 instead) |
| `alert_id`, `alert_name`, `severity`, `alert_received_at` | Echoed from the request (`alert_timestamp` becomes `alert_received_at`). Copied by code, not written by the model. |
| `workload_info` | `pod_name`, `workload_name`, `namespace`, `cluster_name` (from `cluster`), `workload_type`, echoed from the request |
| `output` | The RCA. `rca_confidence_score` (number) and `confidence_summary` (the summary text) are two separate fields, as in Causa. `output.validation` is the verdict, score, action and per-rule results. |
| `attempts`, `toolCalls`, `validation` | Model calls used, every tool call attempted, and the validation result (the same verdict as `output.validation`) |

Fields the request left unset (`alert_id`, `severity`, `alert_timestamp`, `cluster`, `workload_name`, `workload_type`, which fall back to `(none)` / `(unknown)` in the input schema) are left out of the response. There is no `id`: the agent stores nothing, so the orchestrator assigns it. The model still returns `confidence_summary` as one object (`{rca_confidence_score, summary_text}`, as in Causa's prompt); the agent splits it afterwards, so the output schema and prompt are unchanged.

## Validation
The engine evaluates every listed ruleset on every output and has no switch on `anomaly_type`. Causa's `oom-killed.yml` has a required rule "exit code 137 or OOMKilled", which would fail every GC diagnosis, and Causa's rules read signals (`heap.after.gc.ratio`) that this engine does not extract. They are kept in `rulesets/reference/` and are not loaded.

`diagnosis-evidence.yml` instead requires that `pods_get` ran for the alerting pod, scores the corroborating calls (events, logs, Prometheus, Jafra) and the answer shape, and fails on any write tool. A diagnosis with only pod status and events scores PARTIAL, not VERIFIED. The gate blocks only UNSUPPORTED and CONTRADICTED.

## Open questions
- **Anomaly-specific validation.** To check "exit code 137" or "heap after GC" the engine needs a way to select a ruleset by `anomaly_type`, or a `signal` that can read tool results by field. Neither exists today.
- **Model.** `claude-sonnet-4-6` on the `vertex` provider follows `hello-world`; Causa's own default is configured by environment.
- **Skills.** Add Kruize, Quarkus or Cryostat skills here (and their servers to `mcp.json`) if the demo needs them.
- **MCP URLs.** `mcp.json` defaults use the in-cluster service names from Causa's MCP config; override with `KUBERNETES_MCP_URL`, `PROMETHEUS_MCP_URL`, `ASYNC_PROFILER_MCP_URL`.
- **Evals.** The runner for `evals/` does not exist in this branch (`causa build-agent` is described in the template README only). `DiagnosisAgentTest` replays case-001 and case-002 through the real agent.
