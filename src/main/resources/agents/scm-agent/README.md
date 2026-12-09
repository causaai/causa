# scm-agent

Turns a GitHub issue (typically a Causa RCA containing a `diag_…` id) into a code fix and a pull request, using only
the GitHub MCP server: no shell and no clone. Claude reads the repo through MCP, and the conversation is the working memory.

## Flow (one run)
| Phase | What | Writes |
|---|---|---|
| P1 | Read the issue, extract `diag_id`, root cause, suggested fixes; non-actionable issue → `FAILED` | none |
| P2 | `retry=0`: an open PR for this issue already exists → `SUCCESS` with that `pr_url` | none |
| P3–P4 | Map the repo incl. config and manifests (≤20 reads); trace every observed signal to code (the RCA is a lead, not the truth); no explanation found → `FAILED` | none |
| P5 | Create `causa/fix-<diag_id>` from `base_branch` (`-r2`, `-r3`… if it exists) | branch |
| P6 | Commit 1 = permanent fix, commit 2 = in-repo temporary mitigations (e.g. manifest resources); every change carries a `Causa fix / Causa temporary mitigation (<diag_id>)` comment explaining why (`create_pr=false` stops here → `SUCCESS`, `pr_url: null`) | commits |
| P7 | Open the PR (`Fixes #n`, root cause, changes, assessment of suggestions) → `SUCCESS` regardless of tests | PR |
| P8 | Poll GitHub Actions up to `ci_max_polls` times → `tests_passed` `YES` / `NO` / `NA` | none |
| P9 | If `tests_passed` is `YES`: comment on the issue with the PR link | comment |

## Output
```json
{ "issue_url": "https://github.com/owner/repo/issues/1", "pr_url": "https://github.com/owner/repo/pull/2",
  "status": "SUCCESS", "tests_passed": "YES" }
```
`tests_passed: "NA"` = the repo has no workflows, or there is no CI result (no PR, or still running after the last poll).
Causa also attaches its `validation` report to the output.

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
