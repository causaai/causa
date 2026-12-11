---
name: ci-check
description: Determine the GitHub Actions result for the fix PR with a bounded number of polls.
---

# CI check

You have no sleep tool. Each poll is one tool call, and the time between polls is the time you spend thinking.
Stay within `ci_max_polls`.

## Steps
1. `github__actions_list` with `method: "list_workflows"`. If there are no workflows: `tests_passed: "NA"`.
   Stop polling (this is not a failure).
2. Poll: `github__actions_list` with `method: "list_workflow_runs"` and
   `workflow_runs_filter: { "branch": "<fix branch>" }`. Match runs whose `head_sha` equals your commit SHA.
   Alternatively `github__pull_request_read` with `method: "get_check_runs"` (or `get_status`) and the PR number.
3. Interpret:
   - no matching run yet, or `status` in queued / in_progress / waiting → poll again (up to the limit)
   - all matching runs `status: completed` and `conclusion: success` → `"YES"`
   - any `conclusion` failure / cancelled / timed_out → `"NO"` (optionally look at `github__get_job_logs` with `run_id`,
     `failed_only: true`, `tail_lines: 40` to mention the cause in your NOTES)
   - still not completed after the last poll → `"NA"`
4. Keep the run's `html_url` for the issue comment (P9, only when `"YES"`).

Do not modify the PR or re-run workflows. Never claim CI passed without a completed, successful run in the results.
