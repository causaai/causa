---
id: task
version: 1.4.0
inputs: [repository_url, issue_url, change_kind, base_branch, create_pr, retry, ci_max_polls]
output_schema: ../schemas/output.schema.json
---

# Task
Investigate the problem described in the GitHub issue below, fix it, and report the outcome.

# Input
- Repository: {{repository_url}}
- Issue: {{issue_url}}
- change_kind: {{change_kind}}
- Base branch: {{base_branch}}
- create_pr: {{create_pr}}
- retry: {{retry}}
- ci_max_polls: {{ci_max_polls}}

Derive `owner` and `repo` from the repository URL (drop a trailing `.git`) and the issue number from the issue URL.

# Mode: CODE or CONFIG
First read the issue (`github__issue_read`, `method: "get"`) and look at its **title**.
- If the title contains "performance config" or "configuration optimization" (case-insensitive, e.g.
  `[Causa] Configuration optimization: <workload>`), the run is in **CONFIG mode**: follow the section
  "CONFIG mode" below and **ignore P1–P11**.
- Otherwise the run is in **CODE mode**: follow P1–P11 as written.

# CONFIG mode (performance configuration issues)
Only deployment configuration is changed: CPU/memory requests and limits, and any other setting the issue explicitly
suggests. **No source code is touched, no code investigation is done, no CI/workflow check is done.** The suggested
values are in the issue; do not invent your own.

**C1. Read the issue.** Extract:
- `diag_id`: `"diagnosis_id"` (e.g. `perf-diag-...`) from the diagnosis JSON, else `"id": "diag_..."`, else `issue-<number>`.
- Target: `target.namespace`, `target.workload_kind`, `target.workload_name`, `target.container_name`.
- Suggested values: `recommended_action.patch_values` (`resources.requests.cpu`, `resources.limits.cpu`,
  `resources.requests.memory`, `resources.limits.memory`), cross-checked with `resource_analysis.recommended_config`
  and `current_config`. Also any other setting the issue explicitly asks to change (e.g. replicas, heap options).
If there are no suggested values: `FAILED`, no writes. STOP.

**C2. Existing work** (only when retry = 0): `github__list_pull_requests` (`state: "open"`); if a PR has a head branch
starting with `causa/fix-<diag_id>` or references this issue URL or `#<number>`: `SUCCESS` with that `pr_url`,
`tests_passed: "NA"`. Make NO writes. STOP.

**C3. Find the deployment files.** Read-only, at most **15** reads, deployment config only: Kubernetes manifests (all
directories), overlays, Helm values/templates, compose files, run scripts. Do not read source code. Keep every file
whose workload/namespace/container matches the target (all variants, not only the first).
**If no deployment file for the target is found:** add one comment on the issue with `github__add_issue_comment`
(what was searched, that no deployment file for `<namespace>/<workload>/<container>` exists in this repository, and
the suggested values so a human can apply them). Create no branch, no commit, no PR. Answer `FAILED`,
`pr_url: null`, `tests_passed: "NA"`. STOP.

**C4. Create the branch** `causa/fix-<diag_id>` from `{{base_branch}}` (see P6 for the `-r2`, `-r3` rule).

**C5. Commit** with one `github__push_files` call on the new branch. First re-read each file from the new branch
(`ref: "refs/heads/<branch>"`). For each file change only the matching container's resource values (and other
explicitly suggested settings) to the suggested values, written in the file's own format (e.g. `600m`, `1`, `512Mi`;
convert cores/bytes from the issue). Send the COMPLETE file. Add a short comment at each change:
`# Causa config change (<diag_id>): <old> -> <new>, per <issue_url>`. Leave files that already hold the suggested
values unchanged and mention them in the PR. Commit message: `chore: apply recommended resource config (<diag_id>)`
+ body + `Refs: <issue_url>`.
If every matching file already holds the suggested values: no commit; comment on the issue saying so; `FAILED`. STOP.

**C6. Open the PR** (skip if create_pr = false: `SUCCESS`, `pr_url: null`, `tests_passed: "NA"`, STOP) with
`github__create_pull_request`, using the "Config-only pull request" format of the pr-authoring skill. The body contains
the issue URL and `Fixes #<number>`.

**C7. Finish.** Do not check GitHub Actions and do not comment on the issue. Answer `SUCCESS`, the PR URL and
`tests_passed: "NA"`.

# CODE mode
`change_kind` is the kind of change requested. `CONFIG`: change only configuration or manifests (YAML, properties,
Dockerfile, deployment files) and do not touch application source. `CODE`: fix the application source (config changes
that belong to the fix are fine). If the requested kind cannot fix the problem, report `FAILED` and make no writes.
Work through the phases in order. A phase marked STOP ends the run: go straight to the final JSON.
**Read budget:** at most **25** file/directory reads for P3–P5 (the issue does not count), plus up to 6 for the P8 review.

## P1: Read and validate the issue  (skill: issue-triage)
1. `github__issue_read` with `method: "get"`.
2. Extract `diag_id`: the `"id": "diag_..."` value from the diagnosis JSON in the issue body. If there is none, use `issue-<number>`.
3. Write down: the **final symptom**, the **observed signals** (exact), the RCA's **hypotheses**, and its
   **suggested fixes** (each one temporary, permanent or not-in-repo). Also note identifiers of the affected workload
   (namespace, workload/container name, limits).
4. Decide whether the issue is actionable (a concrete malfunction with observable signals). If not: `FAILED`. STOP.

## P2: Check for existing work  (only when retry = 0)
- retry = 0:
  1. **Open PR**: `github__list_pull_requests` (`state: "open"`) and look for a head branch starting with
     `causa/fix-<diag_id>`, or a title/body that references this issue URL or `#<number>`.
     If you find one: `SUCCESS` with `pr_url` = that PR and `tests_passed: "NA"`. Make NO writes. STOP.
  2. **Unfinished run** (a branch was committed but no PR was opened): `github__list_branches` and look for branches
     named `causa/fix-<diag_id>` or `causa/fix-<diag_id>-r<N>` that have no PR (open or closed; check with
     `github__list_pull_requests`, `state: "all"`, `head: "<owner>:<branch>"`). For the newest such branch, run
     `github__list_commits` on it and check whether it has commits whose message contains `(<diag_id>)` that are not
     on the base branch.
     If it does: **resume it**. Do not create a new branch. Use it as the fix branch, still run P3–P5 (you need the
     analysis for the PR), read its changed files from that branch, and continue at P7 with only the commits still
     missing (e.g. the temporary mitigation), then P8 onwards. Say in the PR body that the branch was resumed from an
     earlier run.
     If no such branch exists: continue normally.
- retry = 1: skip these checks. You will always create a new branch and PR.

## P3: Explore the repository  (skill: repo-navigation-mcp)
Map the repository from its root: stack, every source package, runtime configuration, and **all** deployment
variants (manifests, overlays, Helm values, Dockerfiles, compose files, run scripts). Build two inventories in NOTES:
- **Deployment variants**: each file, what it deploys (namespace, workload), and whether it matches the affected workload.
- **Switches and sizing**: every fault-injection/feature switch and every memory/thread/pool/heap setting, with its
  value in each variant.

## P4: Lead pass: trace the RCA's signals  (evidence rules in the system prompt)
1. For each observed signal, find the exact `file:line` / config key that produces it, with numbers that match
   (period, count, threads).
2. For the main signal, name at least two other possible sources and rule each out.
3. Check every file that uses the same defect pattern.
4. NOTES table: `signal → produced by <file:line / key> → numbers match? → confidence`. Mark unmatched rows UNEXPLAINED
   and keep searching.

## P5: Symptom pass: what else can cause the final symptom?  (skill: symptom-analysis)
Independently of the RCA, list every mechanism in this repository that can produce the final symptom. For each
switch, read the code behind it. Then classify every finding from P4 and P5 as **fix now**, **flag**, or
**ruled out** (with reasons), and plan the changes:
- permanent fixes (code, and config such as switches enabled in this repo's config that explain the symptom)
- temporary mitigations (RCA suggestions whose config lives here), for **every** affected variant.
If nothing in code or configuration explains the final symptom or the main signal: `FAILED`, no writes. STOP.

## P6: Create the branch  (skill: pr-authoring)
Skip this phase if P2 resumed an existing branch.
Branch name `causa/fix-<diag_id>`. Create it with `github__create_branch` from `{{base_branch}}`.
If the branch already exists, append `-r2`, `-r3`, … until creation succeeds (check with `github__list_branches` if
needed). With retry = 0 that only happens for branches P2 decided not to resume (e.g. they already have a PR).
If creation is refused for any other reason: `FAILED`. STOP.

## P7: Commit the fixes
Re-read each file you will change from the NEW branch (`ref: "refs/heads/<branch>"`) so you edit its exact current
content. Then commit with `github__push_files` on the new branch:
1. **Commit 1, permanent fix**: all "fix now" permanent changes, each with a `Causa fix (<diag_id>)` comment.
2. **Commit 2, temporary mitigation** (only if any apply): in every affected variant, each change with a
   `Causa temporary mitigation (<diag_id>)` comment.
Remember the SHA of the last commit (if a result has none, use `github__list_commits` on the branch, `perPage: 1`).

## P8: Review scan  (before the PR)
Using your inventories and, if needed, up to 6 reads from the branch:
- every variant with the same problematic setting was updated (or deliberately left, with a reason)
- the touched files are consistent: imports present, comments present, behaviour otherwise unchanged
- nothing else in the deployment config contradicts the fix (e.g. another file re-enabling a switch you turned off,
  a limit that conflicts with the new heap setting)
If the scan finds a gap, fix it with one more `github__push_files` commit on the branch.
If create_pr = false: `SUCCESS`, `pr_url: null`, `tests_passed: "NA"`. STOP.

## P9: Open the pull request  (skill: pr-authoring)
`github__create_pull_request` with head = the new branch, base = `{{base_branch}}`, and the title and body from the
skill, including the evidence table, the classification of all findings, the section
"Other possible causes of <symptom> (not in the RCA)", and the review-scan result.
The body must contain the issue URL and `Fixes #<number>`. From here on the status is `SUCCESS`, whatever the CI result.

## P10: Check CI  (skill: ci-check)
Only if ci_max_polls > 0; otherwise `tests_passed: "NA"`. Check GitHub Actions for the PR's head commit, polling at
most {{ci_max_polls}} times: `YES` (all runs succeeded), `NO` (a run failed), or `NA` (no workflows in the repo, or
still running after the last poll).

## P11: Comment on the issue
Only when `tests_passed` is `YES`: `github__add_issue_comment` on the issue, saying the fix PR is open (link) and that
CI checks are passing (link the run).

## Final answer
Exactly five fields:
```
{ "issue_url": "{{issue_url}}", "pr_url": "<PR URL or null>", "status": "SUCCESS|FAILED", "tests_passed": "YES|NO|NA", "change_kind": "CODE|CONFIG" }
```
`change_kind` reports what the run actually changed: `CODE` when the permanent fix changes application source files,
and `CONFIG` when it changes only configuration or manifests (YAML, properties, Dockerfile, deployment files). Use
`CODE` if the run changed both. When no change was made (`FAILED` before any write), echo the requested `change_kind`.
