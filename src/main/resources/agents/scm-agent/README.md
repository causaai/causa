# scm-agent

Turns a GitHub issue (typically a Causa RCA containing a `diag_…` id) into a code fix and a pull request, using only
the GitHub MCP server: no shell and no clone. Claude reads the repo through MCP, and the conversation is the working memory.

## CONFIG mode (performance configuration issues)
If the issue title contains "performance config" or "configuration optimization" (the orchestrator titles these
`[Causa] Configuration optimization: <workload>`), the agent skips the code investigation and only changes deployment
configuration:
1. Read the suggested values from the issue (`recommended_action.patch_values`) and the target workload/container.
2. `retry=0`: an open PR for the issue already exists → comment on the issue, `SUCCESS` with that `pr_url`. An
   unfinished branch (no PR) is resumed instead of duplicated. `retry=1`: these checks are skipped; a new branch
   (`-r2`, `-r3`, …) and a new PR are always created.
3. Find every deployment file (manifests, overlays, Helm values, compose, scripts) for the target; no source code is read.
4. **No deployment file found → comment on the issue, no branch/PR, `FAILED`.**
5. Staleness check: each matching file's current values must equal the issue's `current_config` (or already equal the
   suggested value). Otherwise (`retry=0`) the issue gets a comment asking for a fresh diagnosis and the run ends
   `FAILED`, no writes. With `retry=1` the PR is raised anyway and the overwritten values are listed under "Warnings".
   Change comments use the file's own comment syntax; JSON files get none (the change is in the commit message and PR).
6. Only the mentioned `resources` requests/limits CPU/ jvm args and envs, memory fields may change (allowlist; nothing else, whatever the issue says).
   The values are validated first (format, request <= limit, JVM flag/env allowlist); on failure the issue
   gets a comment and the run ends `FAILED` with no writes.
7. Otherwise: branch `causa/fix-<diag_id>`, one commit changing only those values
   in all matching files, open the PR. No CI/workflow check and no issue comment: `tests_passed: "NA"`.

## Flow (one run, CODE mode)
| Phase | What | Writes |
|---|---|---|
| P1 | Read the issue, extract `diag_id`, root cause, suggested fixes; non-actionable issue → `FAILED` | none |
| P2 | `retry=0`: an open PR for this issue already exists → `SUCCESS` with that `pr_url` | none |
| P3 | Map the whole repo: every source package, runtime config, **all** deployment variants (manifests, overlays, scripts); inventories of variants and of switches/sizing per variant | none |
| P4 | Lead pass: trace each RCA signal to an exact `file:line`/key with matching numbers (period, count); rule out ≥2 alternatives; check every file using the defect pattern; unmatched → UNEXPLAINED | none |
| P5 | Symptom pass: everything in the repo that can cause the final symptom (memory growth, heap vs limit, pools, switches in every variant); classify **fix now / flag / ruled out** (25 reads for P3–P5). Nothing explains it → `FAILED` | none |
| P6 | Create `causa/fix-<diag_id>` from `base_branch` (`-r2`, `-r3`… if it exists) | branch |
| P7 | Commit 1 = permanent fixes (code, and config such as an enabled switch that explains the symptom), commit 2 = temporary mitigations in every affected variant; each change has a `Causa fix / Causa temporary mitigation (<diag_id>)` comment | commits |
| P8 | Review scan: all variants updated, touched files consistent, no contradicting config (≤6 reads; extra commit if a gap is found). `create_pr=false` stops here → `SUCCESS`, `pr_url: null` | commit (if needed) |
| P9 | Open the PR: evidence table, classification, "Other possible causes of \<symptom\> (not in the RCA)", deployment variants, review scan → `SUCCESS` regardless of tests | PR |
| P10 | Poll GitHub Actions up to `ci_max_polls` times → `tests_passed` `YES` / `NO` / `NA` | none |
| P11 | If `tests_passed` is `YES`: comment on the issue with the PR link | comment |

Fault-injection switches: never deleted from code; one that is enabled in this repo's config and explains the symptom is
turned off there (permanent fix); one that is off in the repo is flagged ("check the live environment for overrides").

## Output
```json
{ "issue_url": "https://github.com/owner/repo/issues/1", "pr_url": "https://github.com/owner/repo/pull/2",
  "status": "SUCCESS", "tests_passed": "YES", "change_kind": "CODE" }
```
`tests_passed: "NA"` = the repo has no workflows, or there is no CI result (no PR, or still running after the last poll).
`change_kind` is `CODE` (application source changed) or `CONFIG` (only configuration/manifests changed). The input has the
same field (the requested kind), and the `change-kind-matches-request` rule requires the two to be equal. The output value selects the
validation ruleset. Causa also attaches its `validation` report to the output.

## Validation
`validation.select` in `agent.yaml` picks rulesets from the output's `change_kind`:
`CODE` → `common` + `code-fix`, `CONFIG` → `common` + `config-fix`.
- `common`: issue grounding, repo exploration, branch/commit/PR evidence, and the `no-merge` / `no-delete` exclusions.
- `code-fix` / `config-fix`: change kind, tests not failed, source/manifest files inspected, and an `llm_check` judge
  (`fix-addresses-issue`) that asks the agent's own model whether the fix addresses the issue.

The exclusions match only executed calls. A merge or delete the model attempts is stopped by `deny_tools`
and shows as `blocked` in the trace; it does not fail validation (see `ToolPermissionsTest` and `ValidationEngineTest`).

### The LLM judge
The judge prompt can quote the run's evidence, so its `YES` is grounded in what the agent did, not in its own summary:
- `${input.NAME}`: a request input (for example `${input.issue_url}`).
- `${output.NAME}`: a field of the agent's answer.
- `${trace.<server.tool glob>}`: the arguments and result of the **executed** calls to matching tools, for example
  `${trace.github.push_files}`. Blocked and errored calls are left out. Capped at 6000 characters; `(no matching call)`
  when nothing matches.

`code-fix.yml` / `config-fix.yml` give the judge the issue (`issue_read`), the committed files (`push_files`), the PR
created (`create_pull_request`) and the PRs listed (`list_pull_requests`). The judge answers `YES` in either of two
cases: the commits are the right kind of change for the issue, or no commit was made because an existing PR for the issue
was returned. Anything else is `NO`. The rule is `supporting` (weight 3), not `required`, so a `NO` never forces
`UNSUPPORTED` by itself. It lowers the score, though: with `thresholds: { supported: 0.5, partial: 0.3 }` a score below
0.5 is `PARTIAL` (gate `draft`) and below 0.3 is `UNSUPPORTED` (gate `block`).

If the judge call itself fails or returns nothing, the rule reports `no_evidence`. The rulesets are parsed when the
agent is built at startup, so restart the server after editing them before a live run.

## Running the evals

| | Offline (fake LLM, fake GitHub) | Live (real model, real GitHub) |
|---|---|---|
| Command | `mvn test -Dtest=ScmAgentEvalTest` | `mvn quarkus:dev`, then `curl` the case's `input.json` (see Setup) |
| Model | `evals/*/fake-llm.json` script replays tool calls and the answer | the agent's configured model |
| GitHub | `FakeMcpConnector`; nothing is contacted | the hosted GitHub MCP server; real writes |
| Judge | the fake model auto-answers `YES` to any prompt containing "Answer YES or NO" | the same real model; it can answer `NO` |
| Needs | nothing | `GITHUB_TOKEN`, Vertex credentials |
| Checks | `case-001` / `case-002`: the agent loads, `change_kind` selects the `code-fix` / `config-fix` ruleset, the run is `VERIFIED` | whether the model and the judge behave correctly |

**Offline.** The repo and issue URLs in an offline case are only labels: `input.json`, `fake-llm.json` and
`FakeMcpConnector` must agree with each other. The fake echoes the `owner` and `repo` from each tool call, so any
placeholder (`example-org/sample-app`) works. Because the fake judge always says `YES`, offline runs do **not** test
the judge prompts. Use a live run for that.

**Live.** Run only `case-001` and `case-002`; they need a real repo and issue (edit their `input.json`).
- They write a branch and a PR. With `retry: 0` the agent returns an existing open PR for the issue and writes nothing.
  With `retry: 1` it always creates a new branch and PR (`-r2`, `-r3`, ...), so close the extras afterwards.
- Read `output.validation` in the response: each rule's `status` and `detail`, including the judge's one-line reason.
- Merge and delete guardrails are not an eval case: a real model is never offered `*merge*` / `*delete*` tools, so a run
  cannot reproduce an attempt. They are unit-tested in `ToolPermissionsTest#scmAgentCannotMergeOrDeleteAndTheModelIsNotOfferedThoseTools`
  and `ValidationEngineTest`. To check them against a running server (needs `causa.demo.tool-endpoints=true`, the default
  under `mvn quarkus:dev`):
  ```bash
  # policy decision per tool: merge/delete/fork show "allowed": false
  curl -s localhost:8080/api/agents/scm-agent/tools | jq '.[] | select(.tool|test("merge|delete|fork")) | {tool, allowed, reason}'
  # attempt a merge through the policy: 403, outcome "blocked"; nothing reaches GitHub
  curl -s -w '\nHTTP %{http_code}\n' -XPOST localhost:8080/api/agents/scm-agent/tools/call \
    -H 'Content-Type: application/json' \
    -d '{"server":"github","tool":"merge_pull_request","arguments":{"owner":"OWNER","repo":"REPO","pullNumber":1}}'
  ```
- The unrelated-fix (`UNSUPPORTED`, gate `block`) and missing-issue-grounding (`INCONCLUSIVE`, gate `draft`) scenarios
  are rule-level checks, covered without a model in `ValidationEngineTest#scmAgentEvalsForCodeFixAndConfigFix`.
- `expected.json` is a grading note; no test reads it.

## Input
```json
{ "repository_url": "https://github.com/owner/repo.git", "issue_url": "https://github.com/owner/repo/issues/1",
  "base_branch": "main", "create_pr": true, "retry": 0, "ci_max_polls": 6 }
```
`retry`: `0` = skip if an open PR for the issue exists; `1` = always create a new branch and PR.

## Setup
- `mcp.json` → server `github` = hosted `https://api.githubcopilot.com/mcp/` with
  `Authorization: Bearer ${GITHUB_TOKEN}` and `X-MCP-Toolsets: repos,issues,pull_requests,actions`.
- `GITHUB_TOKEN`: a fine-grained PAT for the target repo with Contents RW, Pull requests RW, Issues RW, Actions R, Metadata R.
- Vertex: `GCP_PROJECT`, `GCP_LOCATION`, plus Application Default Credentials.

```bash
GITHUB_TOKEN=... GCP_PROJECT=... GCP_LOCATION=... ./mvnw quarkus:dev
curl -s -XPOST localhost:8080/api/agents/scm-agent/run -H 'Content-Type: application/json' \
  -d @src/main/resources/agents/scm-agent/evals/case-001/input.json
```
The request runs for minutes (many model turns + CI polling); use a long client timeout.

## Safety
Default-deny tool policy: the only writes are `create_branch`, `push_files`, `create_pull_request`, `add_issue_comment`.
Merge, delete, update, fork, review and workflow triggers are denied. The ruleset additionally marks any executed merge
or delete as `CONTRADICTED`.

## Limitations
- No compile or test before the commit; CI on the PR is the only check (and only if the repo has workflows).
- Files are rewritten whole (MCP has no patch tool), so this suits small and medium files.
- No sleep tool: CI is polled a bounded number of times and may end as `PENDING`.
- Context grows with every file read; the prompt enforces a read budget and NOTES. Very large repos may need the flow
  split into chained agents.
- Validation and correction happen after the GitHub writes; the prompt forbids repeating writes during a correction.
