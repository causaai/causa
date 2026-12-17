# Orchestrator — Design Document

**Document Type:** Design  
**Status:** First cut implemented on `bobathon/orchestrator-agent` (persistence, validation and real GitHub issue creation deferred)  
**Owner (dev):** Bhanvi  
**Related:** Agent framework (PR #309, `com.causa.app.agent`), Diagnosis / Performance / SCM agents (not built yet), GitHub MCP server (other team)  
**Last Updated:** 2026-12-09

---

## 1. Purpose

The Orchestrator is the **control plane** of the Causa multi-agent platform. It does **not** perform RCA, Kruize analysis, or source edits. It:

1. Accepts a **trigger** (alert, timer, or manual call)
2. Selects a **workflow** (`DEMO_1` or `DEMO_2`)
3. Runs the workflow's steps in order: calls a **worker agent** through the `AgentRegistry`, or runs a **built-in action** (create the GitHub issue)
4. Passes **handoff data** from each step to the next
5. **Logs** every transition so a stuck run can be located

Worker agents (diagnosis, performance, scm) do the domain work. The Orchestrator has no LLM and calls no MCP server.

---

## 2. Locked decisions (Bobathon)

| Decision | Choice | Rationale |
|----------|--------|-----------|
| Shape | Plain CDI bean (`WorkflowOrchestrator`), **not** an `AgentInstance`, never registered in `AgentRegistry` | `AgentBuilder` requires an LLM, prompts and schemas; the orchestrator has none. Keeps PR #309 code untouched |
| Where it lives | `com.causa.app.orchestrator`, resources in `src/main/resources/orchestrator/` (outside `agents/`) | `AgentRegistry` only scans `agents/`, so it never tries to build the orchestrator |
| Routing | **Deterministic workflows** from `DEMO_*.yaml` | Demo paths are fixed; no LLM, no `SupervisorAgent` |
| Calling workers | `AgentRegistry.find(name).run(JsonNode)` behind `AgentInvocationGateway` | The existing framework's only invoke path |
| Handoff to SCM | **Synchronous** in the same run | Orchestrator calls scm right after the issue step |
| DEMO_2 trigger | **The orchestrator polls the performance agent** on a timer; the performance agent never calls the orchestrator | One playbook owner |
| GitHub issue | **Created by the orchestrator** in both demos (stub until the GitHub MCP server is ready) | Workers no longer need to produce `issue_url` |
| Persistence | **Deferred.** No DB; every state change is a log line | Done next time |
| Validation | **Deferred.** No validation hook yet | Done next time |
| Dedupe | In memory, lost on restart | Good enough for the first cut |
| Tests | None yet | Done next time |

**Out of scope for this design (Bobathon):** A2A, HITL, async GitHub webhook resume, LangChain4j `SupervisorAgent`, raw JDBC from the Orchestrator, a duplicate `/agent/invoke`.

> PR #308 (`AgentFactory`, `AgentLoader`, `RunnableAgent`, `POST /agent/invoke`) is closed and is **not** used. PR #309 replaced that platform with `com.causa.app.agent` (`AgentRegistry`, `AgentInstance`, `POST /api/agents/{id}/run`).

---

## 3. Position in the system

```
 Triggers                      Orchestrator (com.causa.app.orchestrator)          Existing (unchanged)
┌───────────────────┐        ┌──────────────────────────────────────┐        ┌────────────────────────┐
│ Demo2Poller       │───────►│ WorkflowOrchestrator                    │        │ AgentRegistry.find()   │
│  (timer, off)     │        │  dedupe → map → load → seed → run    │        │   ├─ diagnosis  (todo) │
│ REST              │───────►│            │                         │        │   ├─ performance(todo) │
│  /api/orchestrator│        │            ▼                         │ invoke │   └─ scm        (todo) │
│  /demo/{1|2}      │        │      WorkflowEngine ── Gateway ──────┼───────►│                        │
└───────────────────┘        │            │                         │        └────────────────────────┘
                             │            └── IssueCreator (stub) ··┼··► GitHub MCP (other team, later)
                             └──────────────────────────────────────┘
                                   logs: RUN_ / STEP_ / DUPLICATE
```

---

## 4. Triggers and workflow selection

| Trigger | Entry | Workflow | First agent |
|---------|--------|----------|-------------|
| `ALERT` | `POST /api/orchestrator/demo/1` for now (alert webhook wiring later) | `DEMO_1` | `diagnosis` |
| `DEMO_1` | `POST /api/orchestrator/demo/1` | `DEMO_1` | `diagnosis` |
| `SCHEDULE` | `Demo2Poller`: the **orchestrator calls the performance agent** every `poll-interval` | `DEMO_2` | `performance` |
| `DEMO_2` | `POST /api/orchestrator/demo/2` | `DEMO_2` | `performance` |

Selection rule (`TriggerMapper`, case-insensitive):

```
if trigger in {ALERT, DEMO_1}    → DEMO_1
if trigger in {SCHEDULE, DEMO_2} → DEMO_2
else → rejected (OrchestratorException → HTTP 400)
```

---

## 5. End-to-end flows

### 5.1 DEMO_1 — Automated source fix (prod issue)

```
ALERT
  → WorkflowOrchestrator: dedupe on alert_fingerprint, seed handoff, correlationId
  → step 1  agent diagnosis                    → diagnosis_json
  → step 2  action create_github_issue         → issue_url          (requires diagnosis_json)
  → step 3  agent scm, changeKind=CODE         → pr_url             (requires issue_url, diagnosis_json)
  → SUCCEEDED, output = final handoff
```

### 5.2 DEMO_2 — Automated config fix, polled

```
timer tick (Demo2Poller; skipped if the previous tick is still running)
  → step 1  agent performance                  → optimizations_found, performance_diagnosis_json
       optimizations_found != true  → run ends as NO_ACTION (normal for most polls)
  → step 2  action create_github_issue         → issue_url          (requires performance_diagnosis_json)
       finding already completed    → run ends as SKIPPED_DUPLICATE
       finding already has an issue → that issue is reused
  → step 3  agent scm, changeKind=CONFIG       → pr_url             (requires issue_url, performance_diagnosis_json)
  → SUCCEEDED, output = final handoff
```

### 5.3 Step loop (`WorkflowEngine`)

```
for each step in workflow.steps:
  log STEP_START
  if any key in step.requires is missing from the HandoffBag → STEP_FAIL, run FAILED (no worker call)
  repeat up to 1 + maxRetriesPerStep times:
      agent step  → merge step.parameters into the bag; gateway.invoke(agent, bag snapshot); merge output into the bag
      action step → create_github_issue
      on a retryable failure → STEP_RETRY and try again
      on a fatal failure (timeout, invalid input, agent missing, gateway rejection) → stop retrying
  still failing → STEP_FAIL, run FAILED   (onFailure: abort)
  log STEP_END
  if step.continueWhen is set and bag[continueWhen] is not true → run NO_ACTION
  if step.onSuccess == complete → leave the loop
SUCCEEDED
```

---

## 6. Core contracts

### 6.1 Worker contract

A worker is any agent in `AgentRegistry`. The orchestrator calls `AgentInstance.run(JsonNode input)` and reads `AgentResult.output()`:

- **Input:** a copy of the whole handoff, with the step `parameters` (e.g. `changeKind`) merged in at the top level.
- **Output:** a JSON object whose top-level fields are merged into the handoff (an existing key is overwritten).
- **Failure:** `AgentInputException` → fatal; `AgentOutputException` or any other runtime error → retryable; agent not in the registry → fatal.

Each worker's `input.schema.json` must therefore accept the handoff fields (`correlationId`, `target_workload`, `alert_fingerprint`, upstream outputs) and, for scm, `changeKind`. If the schema rejects unknown fields, the step fails with `AgentInputException`.

### 6.2 Handoff (`HandoffBag`)

| Key | Set by | Used by |
|-----|--------|---------|
| `correlationId` | Orchestrator (generated if the caller sends none) | all steps |
| `target_workload` | caller / poller (optional for DEMO_2) | workers, issue title |
| `alert_fingerprint` | caller (DEMO_1) | run-level dedupe |
| `repository_url` | DEMO_1: alert labels; DEMO_2: server config only (`causa.orchestrator.performance-agent.repository-url`; caller body ignored) | `create_github_issue`, scm |
| `diagnosis_json` | diagnosis | issue step, scm (DEMO_1) |
| `performance_diagnosis_json` | performance | issue step, scm (DEMO_2) |
| `optimizations_found` | performance | `continueWhen` in DEMO_2 |
| `issue_url` | **orchestrator** (`create_github_issue`) | scm |
| `changeKind` | workflow step `parameters` | scm (`CODE` / `CONFIG`) |
| `pr_url` | scm | workflow output |

Workers do **not** read each other's memory; the orchestrator passes data.

### 6.3 Result (`WorkflowRunResult`)

`runId`, `workflow`, `status`, `output` (the final handoff), `steps[{name, type, outcome, attempts, durationMs, error}]`, and for FAILED `failedStep` + `error`.

| Status | Meaning | HTTP |
|--------|---------|------|
| `SUCCEEDED` | every step completed | 200 |
| `NO_ACTION` | `continueWhen` was false (nothing to do) | 200 |
| `SKIPPED_DUPLICATE` | same alert already running, or the finding is already done | 200 |
| `FAILED` | a step failed after its retries | 502 |

Unknown demo number → 404; unknown trigger → 400; unreadable workflow file → 500.

---

## 7. Workflow files and configuration

There is no `agent.yaml` for the orchestrator. Its inputs are the workflow files (`src/main/resources/orchestrator/workflows/`) and configuration.

```yaml
# DEMO_1.yaml
name: DEMO_1
steps:
  - agent: diagnosis
    operation: run
    onSuccess: next
    onFailure: abort
  - action: create_github_issue
    requires: [diagnosis_json]
    onSuccess: next
    onFailure: abort
  - agent: scm
    operation: run
    requires: [issue_url, diagnosis_json]
    parameters:
      changeKind: CODE
    onSuccess: complete
    onFailure: abort
```

`DEMO_2.yaml` has the same shape: `performance` (with `continueWhen: optimizations_found`), then `create_github_issue` (requires `performance_diagnosis_json`), then `scm` with `changeKind: CONFIG`.

| Step field | Meaning |
|------------|---------|
| `agent` / `action` | exactly one is set. Known actions: `create_github_issue` |
| `operation` | informational; registry agents have a single `run` entry point |
| `requires` | handoff keys that must be present before the step runs |
| `parameters` | merged into the worker input and the handoff |
| `continueWhen` | handoff key that must be true after the step, else the run ends as `NO_ACTION` |
| `onSuccess` | `next` (default) or `complete` |
| `onFailure` | `abort` (the only supported value) |

`WorkflowDefinitionLoader` validates these when it loads a file and reads nothing but `DEMO_<n>.yaml`.

Configuration (`application.properties`):

```properties
causa.orchestrator.max-agent-invokes-per-run=5
causa.orchestrator.max-retries-per-step=1
causa.orchestrator.step-timeout=300s
causa.orchestrator.performance-agent.enabled=false          # poller is off unless enabled
causa.orchestrator.performance-agent.initial-delay=1m
causa.orchestrator.performance-agent.poll-interval=10m
causa.orchestrator.performance-agent.target-workloads=      # optional list; empty = the performance agent decides
causa.orchestrator.performance-agent.repository-url=https://github.com/shekhar316/quarkus-perf-sample-app  # bobathon default; server-side only
```

---

## 8. Component design

Package `com.causa.app.orchestrator`. No existing agent, MCP, spec or validation class was edited; the only build change is the `quarkus-scheduler` dependency.

| Component | Does | Does not |
|-----------|------|----------|
| `WorkflowOrchestrator` | One run: map trigger, take the dedupe lock, seed the handoff, run the engine, release the lock in `finally` | Use an LLM or MCP; register itself in the registry |
| `TriggerMapper` | Trigger → workflow name | |
| `WorkflowDefinitionLoader`, `WorkflowDefinition`, `WorkflowStep` | Load and validate `DEMO_*.yaml` | Load `agent.yaml` |
| `HandoffBag` | Shared state between steps, typed keys | |
| `WorkflowEngine` | Step loop, requires check, retry, abort, `continueWhen`, the issue action | Call workers directly |
| `AgentInvocationGateway` | Allowlist (agents named in the workflow), max invokes per run, per-call timeout | Know about the agent framework classes |
| `WorkerInvoker`, `RegistryWorkerInvoker` | Interface plus the implementation over `AgentRegistry.find(name).run(input)` | |
| `IssueCreator`, `StubIssueCreator` | Create the issue; the stub logs and returns `stub://issue/<fingerprint>` | Create a real issue until the GitHub MCP server is wired |
| `IssueBodyBuilder` | Fixed-template issue title and body (no LLM) | |
| `DedupeService` | In-memory duplicate protection | Survive a restart |
| `Demo2Poller` | `@Scheduled` timer that triggers DEMO_2 | Run when disabled; overlap itself (`concurrentExecution = SKIP`) |
| `api/OrchestratorResource` | `POST /api/orchestrator/demo/{1\|2}`, body is the initial handoff | |

### 8.1 Dedupe

`DedupeService` stops the same work being done twice. It is in memory, so it resets on restart.

1. **Run lock, by `alert_fingerprint`.** A run for an alert fingerprint that is already running is skipped (`SKIPPED_DUPLICATE`). The lock is released in a `finally`. A run with no `alert_fingerprint` is never blocked; DEMO_2 overlap is prevented by the scheduler's `SKIP`.
2. **Finding fingerprint** (first 16 hex chars of SHA-256 over `target_workload` + the diagnosis text). It is computed in the issue step.
   - A finding that already has an issue **reuses** that issue, so a failure in scm never causes a second issue.
   - A finding whose run reached the end is **completed**, and later runs for it end as `SKIPPED_DUPLICATE` at the issue step.

Limits: the performance agent is still called on every poll (the fingerprint needs its output); a finding is never retried after completion until a restart, even if its PR was closed unmerged; and a diagnosis whose text changes between runs (likely when an LLM writes it) gets a new fingerprint and is not deduplicated.

### 8.2 Guardrails

- The gateway only invokes agents named in the current workflow.
- At most `max-agent-invokes-per-run` invokes per run (retries count).
- Each call has `step-timeout`. A worker cannot be cancelled mid-call, so on timeout the gateway stops waiting and marks the step failed while the worker may finish in the background. A timeout is **not** retried, so a slow worker is never started twice.
- The orchestrator calls no kubernetes, prometheus, kruize or JDBC.

### 8.3 Integration with existing code

- **Invoke path:** `AgentRegistry.find("diagnosis"|"performance"|"scm")` then `.run(input)`. Until those agents exist in `resources/agents/`, a live run fails at step 1 with `agent '<name>' is not available in the registry`.
- **GitHub:** `IssueCreator` is a `@DefaultBean`. When the GitHub MCP implementation lands as a normal bean, it replaces the stub with no other change.
- **Alert path (later):** webhook → `TriggerMapper` → orchestrator run, not direct `DiagnosticService`.

---

## 9. Persistence model — DEFERRED (not in the first cut)

> **Status: not implemented.** The first cut keeps no state in a database: every transition is a log line (§11) and dedupe is in memory (§8.1). This section is the plan for the next iteration. When it is built, an `OrchestratorPersistence` port (called by `WorkflowEngine` on run start, step end and run end) is added; today there is no such class.

Platform owns schema; Orchestrator writes through ports.

### 9.1 What already exists (reuse)

| Table | Keep using for |
|-------|----------------|
| `alerts` | DEMO_1 trigger payload / fingerprint source |
| `diagnostics` | Diagnosis agent RCA output (link from workflow) |
| `llm_configs` / `external_configs` / `configurations` | Platform shared config (unchanged) |

### 9.2 New tables for Orchestrator (Bobathon)

| Table | Purpose | Who writes |
|-------|---------|------------|
| `workflow_runs` | One row per DEMO_1 / DEMO_2 execution | Orchestrator |
| `agent_runs` | One row per agent invoke inside a workflow | Orchestrator |
| `validation_results` | Validation Engine outcome per step | Orchestrator (after ValidationEngine) |

Optional later (not required day-1): `workflow_handoff` snapshot table — can live as JSONB on `workflow_runs.handoff` instead.

Status on `workflow_runs`: `PENDING` → `RUNNING` → `COMPLETED` | `FAILED`.

Orchestrator **must not** open JDBC. Permission `platform.persistence: write` means “may call platform persistence ports.”

### 9.3 Relationship diagram

```
alerts (existing)
   │ 1
   │
   │ 0..1                    1
   ├──────────── workflow_runs ──────────────┐
   │                 │ 1                     │
   │                 │                       │
   │                 │ *                     │ *
   │            agent_runs          validation_results
   │                 │
   │                 │ 0..1
   │                 ▼
   └────────── diagnostics (existing, DEMO_1)
```

DEMO_2 may have `alert_id = NULL` and set `trigger_ref` (schedule/demo id) instead.

### 9.4 DDL sketch (PostgreSQL, same ID style as V1)

IDs: `{4-letter-prefix}_{16-char-alphanumeric}` → `VARCHAR(21)`  
- `workflow_runs` → `wfrn_<16>`  
- `agent_runs` → `agrun_<16>` — use `agrr_<16>` (21 chars max: prefix 4 + `_` + 16)  
- Prefer: `wfrn_`, `agrun` is 5 letters — use `agrun` no: use `agnt_<16>` and `vldr_<16>`

```sql
-- =============================================================================
-- Orchestrator / multi-agent workflow tables (proposed V3)
-- =============================================================================

-- 1) One execution of DEMO_1 or DEMO_2
CREATE TABLE IF NOT EXISTS workflow_runs (
    id                 VARCHAR(21)              NOT NULL,  -- wfrn_<16>
    correlation_id     VARCHAR(64)              NOT NULL,
    workflow_name      VARCHAR(32)              NOT NULL,  -- DEMO_1 | DEMO_2
    trigger_type       VARCHAR(32)              NOT NULL,  -- ALERT | DEMO_1 | SCHEDULE | DEMO_2
    status             VARCHAR(32)              NOT NULL,  -- PENDING | RUNNING | COMPLETED | FAILED

    -- Dedupe / concurrency
    alert_fingerprint  VARCHAR(255),
    alert_id           VARCHAR(21),                        -- FK alerts.id (DEMO_1); NULL for DEMO_2
    trigger_ref        VARCHAR(255),                       -- schedule id / demo request id

    -- Workload context (denormalized for listing UI)
    workload_name      VARCHAR(255),
    namespace          VARCHAR(255),
    cluster            VARCHAR(255),

    -- Current pointer
    active_agent_role  VARCHAR(32),                        -- diagnosis | performance | scm
    current_step_index INT                      NOT NULL DEFAULT 0,

    -- Accumulated handoff bag for the run
    handoff            JSONB                    NOT NULL DEFAULT '{}'::jsonb,
    -- Example handoff:
    -- {
    --   "issue_url": "https://github.com/org/repo/issues/42",
    --   "diagnosis_json": { ... },
    --   "performance_diagnosis_json": { ... },
    --   "change_kind": "CODE",
    --   "pr_url": "https://github.com/org/repo/pull/7"
    -- }

    error_message      TEXT,
    started_at         TIMESTAMP WITH TIME ZONE,
    completed_at       TIMESTAMP WITH TIME ZONE,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_workflow_runs PRIMARY KEY (id),
    CONSTRAINT fk_workflow_runs_alert
        FOREIGN KEY (alert_id) REFERENCES alerts (id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_workflow_runs_status
    ON workflow_runs (status);
CREATE INDEX IF NOT EXISTS idx_workflow_runs_correlation
    ON workflow_runs (correlation_id);
CREATE INDEX IF NOT EXISTS idx_workflow_runs_fingerprint
    ON workflow_runs (alert_fingerprint);
CREATE INDEX IF NOT EXISTS idx_workflow_runs_created
    ON workflow_runs (created_at DESC);

-- Partial unique: only one active run per fingerprint (dedupe in-flight)
CREATE UNIQUE INDEX IF NOT EXISTS uq_workflow_runs_active_fingerprint
    ON workflow_runs (alert_fingerprint)
    WHERE alert_fingerprint IS NOT NULL
      AND status IN ('PENDING', 'RUNNING');


-- 2) One row per agent invoke inside a workflow
CREATE TABLE IF NOT EXISTS agent_runs (
    id                 VARCHAR(21)              NOT NULL,  -- agnt_<16>
    workflow_id        VARCHAR(21)              NOT NULL,
    step_index         INT                      NOT NULL,
    agent_role         VARCHAR(32)              NOT NULL,  -- diagnosis | performance | scm
    agent_name         VARCHAR(64)              NOT NULL,  -- diagnosis-agent, ...
    status             VARCHAR(32)              NOT NULL,  -- PENDING | RUNNING | COMPLETED | FAILED | NO_OP

    -- Link to existing domain row when applicable
    diagnostic_id      VARCHAR(21),                        -- FK diagnostics.id (DEMO_1 diagnosis step)

    artifact_type      VARCHAR(64),                        -- DIAGNOSIS_ISSUE | PERF_DIAGNOSIS_ISSUE | PULL_REQUEST
    artifact_ref       VARCHAR(512),                       -- issue URL or PR URL
    artifact           JSONB,                              -- diagnosis JSON / PR metadata summary

    attempt            INT                      NOT NULL DEFAULT 1,
    messages           JSONB                    NOT NULL DEFAULT '[]'::jsonb,
    error_message      TEXT,

    started_at         TIMESTAMP WITH TIME ZONE,
    completed_at       TIMESTAMP WITH TIME ZONE,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_agent_runs PRIMARY KEY (id),
    CONSTRAINT fk_agent_runs_workflow
        FOREIGN KEY (workflow_id) REFERENCES workflow_runs (id) ON DELETE CASCADE,
    CONSTRAINT fk_agent_runs_diagnostic
        FOREIGN KEY (diagnostic_id) REFERENCES diagnostics (id) ON DELETE SET NULL,
    CONSTRAINT uq_agent_runs_workflow_step_attempt
        UNIQUE (workflow_id, step_index, attempt)
);

CREATE INDEX IF NOT EXISTS idx_agent_runs_workflow
    ON agent_runs (workflow_id, step_index);
CREATE INDEX IF NOT EXISTS idx_agent_runs_role_status
    ON agent_runs (agent_role, status);


-- 3) Validation outcome for a step (platform Validation Engine)
CREATE TABLE IF NOT EXISTS validation_results (
    id                 VARCHAR(21)              NOT NULL,  -- vldr_<16>
    workflow_id        VARCHAR(21)              NOT NULL,
    agent_run_id       VARCHAR(21)              NOT NULL,
    agent_role         VARCHAR(32)              NOT NULL,
    validation_profile VARCHAR(64)              NOT NULL,  -- perf-diagnosis | scm-code-change | ...
    status             VARCHAR(32)              NOT NULL,  -- PASS | FAIL | SKIPPED | STUB

    score              NUMERIC(5, 4),
    summary            TEXT,
    details            JSONB                    NOT NULL DEFAULT '{}'::jsonb,

    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_validation_results PRIMARY KEY (id),
    CONSTRAINT fk_validation_results_workflow
        FOREIGN KEY (workflow_id) REFERENCES workflow_runs (id) ON DELETE CASCADE,
    CONSTRAINT fk_validation_results_agent_run
        FOREIGN KEY (agent_run_id) REFERENCES agent_runs (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_validation_results_workflow
    ON validation_results (workflow_id);
CREATE INDEX IF NOT EXISTS idx_validation_results_agent_run
    ON validation_results (agent_run_id);
```

### 9.5 Example rows (DEMO_1 mid-flight → completed)

**`workflow_runs`**

| id | workflow_name | trigger_type | status | alert_id | active_agent_role | handoff (abbrev) |
|----|---------------|--------------|--------|----------|-------------------|------------------|
| wfrn_abc… | DEMO_1 | ALERT | RUNNING | alrt_xyz… | scm | `{ "issue_url": "…/issues/42", "diagnosis_json": {…} }` |
| wfrn_abc… | DEMO_1 | ALERT | COMPLETED | alrt_xyz… | scm | `{ …, "pr_url": "…/pull/7", "change_kind": "CODE" }` |

**`agent_runs`**

| step | agent_role | status | diagnostic_id | artifact_ref |
|------|------------|--------|---------------|--------------|
| 0 | diagnosis | COMPLETED | diag_… | https://github.com/…/issues/42 |
| 1 | scm | COMPLETED | NULL | https://github.com/…/pull/7 |

**`validation_results`**

| agent_role | profile | status |
|------------|---------|--------|
| diagnosis | none/stub | STUB or PASS |
| scm | scm-code-change | PASS |

### 9.6 Who writes what (reminder)

```
ALERT saved          → existing AlertService (as today)
workflow_runs        → Orchestrator (start + each transition)
agent_runs           → Orchestrator (around each invoke)
diagnostics          → DiagnosisAgent path / existing DiagnosticService (Orchestrator links id on agent_runs)
validation_results   → Orchestrator after ValidationEngine returns
```

---

## 10. Validation hook — DEFERRED

Not implemented. When the platform Validation Engine is available, the plan is to call it after configured roles and treat a failure as a step failure (`onFailure: abort` after retries). Until then there is no validation step and no stub in the engine.

| After role | Profile | Checks (intent) |
|------------|---------|-----------------|
| diagnosis | (existing RCA validation or later profile) | Artifact present; optional quality gate |
| performance | `perf-diagnosis` | Freshness, no over-provisioning vs Kruize |
| scm | `scm-code-change` or `scm-config-change` | Relevance/scope vs diagnosis or Kruize |

---

## 11. Limits, failure and logging

Enforced in `AgentInvocationGateway` / `WorkflowEngine` (see §5.3 and §8.2):

- `max-agent-invokes-per-run` — default 5
- `max-retries-per-step` — default 1 (so up to 2 attempts); only retryable failures are retried
- `step-timeout` — default 300s per worker call
- A missing required handoff key fails the step immediately, without calling the worker

On abort the run returns `FAILED` with `failedStep` and `error`, and the handoff so far, so earlier output (for example `issue_url`) is not lost.

### Logging (the only observability for now)

INFO lines in `key=value` form, all with `runId` and `workflow`:

```
RUN_START   runId=… workflow=DEMO_2 trigger=SCHEDULE correlationId=… target=… inputKeys=[…]
STEP_START  runId=… step=1/3 type=agent name=performance requires=[]
GATEWAY_INVOKE runId=… agent=performance invoke=1/5 timeout=PT5M
STEP_END    runId=… step=1/3 name=performance outcome=ok attempts=1 durationMs=… bagKeys=[…]
STEP_SKIP   runId=… step=1/3 reason=NO_ACTION condition=optimizations_found is not true
ISSUE_CREATED / ISSUE_REUSE   runId=… fingerprint=… ref=…
STUB_ISSUE  (WARN) title=… ref=stub://issue/… (no GitHub issue was created)
STEP_RETRY  (WARN) runId=… step=… attempt=2/2 cause="…"
STEP_FAIL   (ERROR) runId=… step=… attempts=… reason="…"
DUPLICATE   runId=… action=skipped-run
POLL_TICK   interval=10m workloads=…
RUN_END     runId=… status=… failedStep=… durationMs=…
```

To find where a run is stuck, look for a `STEP_START` with no matching `STEP_END` or `STEP_FAIL`. The timeout writes `STEP_FAIL`, so a hung worker is still visible. Only key names and counts are logged, not payloads.

---

## 12. LangChain4j — conceptual boundary

```
┌───────────────────────────────────────────────┐
│ Orchestrator (deterministic WorkflowEngine)   │
│  - no ChatModel, no MCP                       │
└──────────────────────┬────────────────────────┘
                       │ AgentRegistry.find(name).run(JsonNode)
          ┌────────────┼────────────┐
          ▼            ▼            ▼
      diagnosis    performance     scm
      (AgentInstance: LLM + MCP + validation, built from agents/<id>/agent.yaml)
```

**Later (optional):** wrap workers as `langchain4j-agentic` agents or use `SupervisorAgent` for open-ended routing. Not needed for the demos.

---

## 13. Implementation status

Done (first cut):

1. Workflow model, loader and validation of `DEMO_*.yaml`
2. `HandoffBag`, `TriggerMapper`
3. `WorkerInvoker` / `RegistryWorkerInvoker`, `AgentInvocationGateway`
4. `WorkflowEngine` (requires, retry, abort, `continueWhen`, issue action)
5. `IssueCreator` stub, `IssueBodyBuilder`, in-memory `DedupeService`
6. `WorkflowOrchestrator`, `Demo2Poller`, `OrchestratorResource`
7. `DEMO_1.yaml`, `DEMO_2.yaml`, `causa.orchestrator.*` config, `quarkus-scheduler`

Checked with throwaway tests using fake workers (since deleted): both demos reach `pr_url`, `NO_ACTION`, `SKIPPED_DUPLICATE`, retry-once-then-abort, and "agent not available" against the real registry.

Next:

- Real `diagnosis`, `performance` and `scm` agents in `resources/agents/`, with input schemas that accept the handoff and `changeKind`
- `IssueCreator` over the GitHub MCP server (needs auth; `McpJsonConfig` has no header support yet, so a proxy that holds the token is the simplest route)
- Persistence (§9) and validation (§10)
- Tests
- Wire the alert webhook to DEMO_1 (see the TODO below; blocked until the alert code is on this branch)

### TODO: when the alert code reaches this branch

Today DEMO_1 can only be started by hand (`POST /api/orchestrator/demo/1`), because this branch has no alert code. The alert webhook lives in the older `com.causa.*` codebase (`origin/mvp_demo`, `origin/main`):

```
Alertmanager → POST /api/v1/webhooks/alerts → WebhookController
   → AlertWebhookValidator → AlertMapper → AlertService.processAlerts() (severity / namespace / cooldown filters, persist)
   → for each accepted alert: DiagnosticService.triggerDiagnostics(alert)      ← this call is what changes
```

When the alert code is added to this branch:

1. Replace the `diagnosticService.triggerDiagnostics(alert)` call with `WorkflowOrchestrator.run("ALERT", input)`. `ALERT` already maps to `DEMO_1`, so the orchestrator needs no change.
2. Build `input` from the accepted `Alert`: `alert_fingerprint` (the alert's cooldown key or id), `target_workload` (workload name), and namespace plus the alert payload.
3. Return the run status (or run id) in the webhook response instead of a diagnostic id.
4. Make `diagnosis` a worker in the registry (for example by wrapping `DiagnosticService`), because DEMO_1 step 1 calls it through `AgentRegistry`.
5. Decide whether `POST /api/orchestrator/demo/{1|2}` stays. It is unauthenticated and only needed while nothing else can start DEMO_1; remove it or protect it once the webhook is wired.
6. Revisit dedupe: `AlertService` already has an in-memory cooldown cache, and `DedupeService` has the run lock on `alert_fingerprint`. Keep one source of truth for "this alert is already being handled".

---

## 14. Non-goals / anti-patterns

- Orchestrator calling Kubernetes/Prometheus/Kruize MCPs directly  
- Orchestrator constructing worker agents itself (the registry owns them)  
- Registering the orchestrator in `AgentRegistry` or giving it an `agent.yaml`  
- A second generic invoke API or a second registry/loader/factory  
- Using LC4j Supervisor as the only way to run fixed demos  
- Async GitHub-issue webhook as a hard dependency for Bobathon (sync handoff is enough)  
- Fat domain skills/rulesets on the Orchestrator  

---

## 15. Open points (confirm with team)

1. **Issue ownership long term:** the orchestrator creates the issue in both demos for now. Long term it may belong in the workers; the stub makes either choice cheap.
2. **GitHub MCP auth:** proxy that holds the token, or header support in `McpJsonConfig`.
3. **Handoff fields in worker schemas:** merge parameters at the top level (current), or nest them under an `orchestrator` object so worker schemas need not list them.
4. **Persistence:** reuse of the existing `diagnostics` table vs new `workflow_runs` only; prefer both (§9).
5. **Async resume:** design extension later if issue creation must be decoupled from SCM.
6. **Dedupe key for LLM-written diagnoses:** hash only stable fields (workload, recommended change) rather than the full text.

---

## 16. Summary

The Orchestrator is a **deterministic, template-driven workflow runner**. It runs `DEMO_1` (alert → diagnosis → issue → scm code PR) and `DEMO_2` (timer → orchestrator polls performance → issue → scm config PR) by calling worker agents through the existing `AgentRegistry`, with synchronous handoff, retry-once-then-abort, an invoke allowlist, and in-memory dedupe. It has no LLM, MCP, DB or persistence in this cut, and every step is logged so a stuck run can be found.
