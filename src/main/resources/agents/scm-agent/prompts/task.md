---
id: task
version: 1.1.0
inputs: [repository_url, issue_url, base_branch, create_pr, retry, ci_max_polls]
output_schema: ../schemas/output.schema.json
---

# Task
Fix the problem described in the GitHub issue below and report the outcome.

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
3. Extract: problem statement, root cause, evidence, suggested fixes.
4. Decide whether the issue is actionable (it states a concrete malfunction and enough detail to locate code).
   If it is not: `FAILED`, explaining why in your NOTES. STOP.

## P2: Check for an existing PR  (only when retry = 0)
- retry = 0: `github__list_pull_requests` (`state: "open"`) and look for a head branch starting with
  `causa/fix-<diag_id>`, or a title/body that references this issue URL or `#<number>`.
  If you find one: `SUCCESS` with `pr_url` = that PR and `tests_passed: "NA"`. Make NO writes. STOP.
- retry = 1: skip this check. You will always create a new branch and PR.

## P3: Map the repository  (skill: repo-navigation-mcp)
List the root (`github__get_file_contents` with `path: ""`, `ref: "{{base_branch}}"`), read the build file, then
list only the directories that match the issue's area. Build a mental map of the relevant modules. Do not read every file.

## P4: Locate the fix
Read the candidate source files (budget: at most 8 file reads in total for P3+P4, excluding the issue).
Identify the exact code responsible for the root cause. Assess every suggested fix from the issue
(applied / mitigation only / not applicable / incorrect) for the PR description. Decide the minimal correct code change.
If you cannot locate the responsible code with confidence: `FAILED`, no writes. STOP.

## P5: Create the branch  (skill: pr-authoring)
Branch name `causa/fix-<diag_id>`. Create it with `github__create_branch` from `{{base_branch}}`.
If the branch already exists (possible when retry = 1), append `-r2`, `-r3`, … until creation succeeds
(check with `github__list_branches` if needed). If creation is refused for any other reason: `FAILED`. STOP.

## P6: Commit the change
Re-read each file you will change from the NEW branch (`ref: "refs/heads/<branch>"`) so you edit its exact current
content. Then make ONE `github__push_files` call on the new branch with the complete new content of every changed file
and a commit message like `fix: <summary> (<diag_id>)`. Remember the commit SHA from the result (if the result has
none, get it with `github__list_commits` on the branch, `perPage: 1`). You need it for the CI check.
If create_pr = false: `SUCCESS`, `pr_url: null`, `tests_passed: "NA"`. STOP.

## P7: Open the pull request  (skill: pr-authoring)
`github__create_pull_request` with head = the new branch, base = `{{base_branch}}`, and the title and body from the skill.
The body must contain the issue URL and `Fixes #<number>`. The PR body is where your analysis lives.
From here on the status is `SUCCESS`, whatever the CI result.

## P8: Check CI  (skill: ci-check)
Only if ci_max_polls > 0; otherwise `tests_passed: "NA"`. Check GitHub Actions for the PR's head commit, polling at
most {{ci_max_polls}} times: `YES` (all runs succeeded), `NO` (a run failed), or `NA` (no workflows in the repo, or
still running after the last poll).

## P9: Comment on the issue
Only when `tests_passed` is `YES`: `github__add_issue_comment` on the issue, saying the fix PR is open (link) and that
CI checks are passing (link the run).

## Final answer
Return JSON matching the output schema:
```
{ "issue_url": "{{issue_url}}", "pr_url": "<PR URL or null>", "status": "SUCCESS|FAILED", "tests_passed": "YES|NO|NA", "change_type": "CODE|CONFIG" }
```
