# scm-agent

Turns a GitHub issue (typically a Causa RCA containing a `diag_…` id) into a code fix and a pull request, using only
the GitHub MCP server: no shell and no clone. Claude reads the repo through MCP, and the conversation is the working memory.

## Flow (one run)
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
  "status": "SUCCESS", "tests_passed": "YES", "change_type": "CODE" }
```
`tests_passed: "NA"` = the repo has no workflows, or there is no CI result (no PR, or still running after the last poll).
`change_type` is `CODE` (application source changed) or `CONFIG` (only configuration/manifests changed); it selects the
validation ruleset. Causa also attaches its `validation` report to the output.

## Validation
`validation.select` in `agent.yaml` picks rulesets from the output's `change_type`:
`CODE` → `common` + `code-fix`, `CONFIG` → `common` + `config-fix`.
- `common`: issue grounding, repo exploration, branch/commit/PR evidence, and the `no-merge` / `no-delete` exclusions.
- `code-fix` / `config-fix`: change type, tests not failed, source/manifest files inspected, and an `llm_check` judge
  that asks the agent's model whether the fix addresses the issue.

The exclusions match only executed calls. A merge or delete the model attempts is stopped by `deny_tools`
and shows as `blocked` in the trace; it does not fail validation (see `evals/case-003-blocked-merge`).

Offline evals: `mvn test -Dtest=ScmAgentEvalTest` replays each `evals/*/fake-llm.json` script, with no real LLM or GitHub.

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
