---
id: task
version: 1.2.0
inputs: [repository_url, issue_url, base_branch, create_pr, retry, ci_max_polls]
output_schema: ../schemas/output.schema.json
---

# Task
Investigate the problem described in the GitHub issue below, fix it, and report the outcome.

# Input
- Repository: {{repository_url}}
- Issue: {{issue_url}}
- Base branch: {{base_branch}}
- create_pr: {{create_pr}}
- retry: {{retry}}
- ci_max_polls: {{ci_max_polls}}

Derive `owner` and `repo` from the repository URL (drop a trailing `.git`) and the issue number from the issue URL.
Work through the phases in order. A phase marked STOP ends the run: go straight to the final JSON.

## P1: Read and validate the issue  (skill: issue-triage)
1. `github__issue_read` with `method: "get"`.
2. Extract `diag_id`: the `"id": "diag_..."` value from the diagnosis JSON in the issue body. If there is none, use `issue-<number>`.
3. Separate **observed signals** (exact messages, counts, cadence, threads, limits, restarts) from the RCA's
   **hypotheses** (root cause, suspected component) and its **suggested fixes** (each one temporary or permanent).
4. Decide whether the issue is actionable (a concrete malfunction with observable signals). If not: `FAILED`. STOP.

## P2: Check for an existing PR  (only when retry = 0)
- retry = 0: `github__list_pull_requests` (`state: "open"`) and look for a head branch starting with
  `causa/fix-<diag_id>`, or a title/body that references this issue URL or `#<number>`.
  If you find one: `SUCCESS` with `pr_url` = that PR and `tests_passed: "NA"`. Make NO writes. STOP.
- retry = 1: skip this check. You will always create a new branch and PR.

## P3: Explore the repository  (skill: repo-navigation-mcp)
Map the repository from its root: stack, source layout, runtime configuration, and deployment manifests.
Let the signals guide you, not the RCA's guess of where the problem is. Budget: at most **20** file/directory reads
for P3+P4, excluding the issue.

## P4: Find the cause(s) in the code
1. For each key signal, find the code or configuration that produces it **exactly**: what triggers it, how often,
   on which threads, with which counts. Include everything that runs periodically or is invoked by the platform
   (schedulers, timers, health/readiness/liveness checks, startup hooks), not only request handlers.
2. Look for every occurrence of the defect pattern in the files you have explored, not only the first one.
3. Write a NOTES table: `signal → explained by <file:line / config> → confidence`. The RCA's hypothesis is right only
   if the code confirms it.
4. Identify the temporary mitigations from the RCA whose configuration exists in this repository (e.g. resource
   limits in manifests).
If no code or configuration explains the main signal: `FAILED`, no writes. STOP.

## P5: Create the branch  (skill: pr-authoring)
Branch name `causa/fix-<diag_id>`. Create it with `github__create_branch` from `{{base_branch}}`.
If the branch already exists (possible when retry = 1), append `-r2`, `-r3`, … until creation succeeds
(check with `github__list_branches` if needed). If creation is refused for any other reason: `FAILED`. STOP.

## P6: Commit the fixes
Re-read each file you will change from the NEW branch (`ref: "refs/heads/<branch>"`) so you edit its exact current
content. Then commit with `github__push_files` on the new branch:
1. **Commit 1, permanent fix**: all code/config changes that fix the cause(s), each change with a
   `Causa fix (<diag_id>)` comment explaining why.
2. **Commit 2, temporary mitigation** (only if any apply): the in-repo mitigation changes, each with a
   `Causa temporary mitigation (<diag_id>)` comment.
Remember the SHA of the last commit (if a result has none, use `github__list_commits` on the branch, `perPage: 1`).
If create_pr = false: `SUCCESS`, `pr_url: null`, `tests_passed: "NA"`. STOP.

## P7: Open the pull request  (skill: pr-authoring)
`github__create_pull_request` with head = the new branch, base = `{{base_branch}}`, and the title and body from the skill.
The body must contain the issue URL and `Fixes #<number>`, and the signal → code evidence table.
From here on the status is `SUCCESS`, whatever the CI result.

## P8: Check CI  (skill: ci-check)
Only if ci_max_polls > 0; otherwise `tests_passed: "NA"`. Check GitHub Actions for the PR's head commit, polling at
most {{ci_max_polls}} times: `YES` (all runs succeeded), `NO` (a run failed), or `NA` (no workflows in the repo, or
still running after the last poll).

## P9: Comment on the issue
Only when `tests_passed` is `YES`: `github__add_issue_comment` on the issue, saying the fix PR is open (link) and that
CI checks are passing (link the run).

## Final answer
Exactly four fields:
```
{ "issue_url": "{{issue_url}}", "pr_url": "<PR URL or null>", "status": "SUCCESS|FAILED", "tests_passed": "YES|NO|NA" }
```
