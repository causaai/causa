---
name: fetch-kruize-recommendations
description: Retrieves the Kruize short-term performance recommendation and usage metrics for a container, and checks it is under-provisioned and fresh.
---

# Fetch Kruize Recommendations

## When to use
At the start of every performance diagnosis, to get the Kruize recommendation and metric data for the target container.

## Steps
1. Call `kruize__listAllExperiments` (no arguments) and find the experiment whose `experiment_name` is `{namespace}|{workload_kind}|{workload_name}|{container_name}` and whose `target_cluster` matches the trigger's `cluster`. Both conditions must match. Note its `status`. If no experiment matches, do not diagnose; say that the experiment is missing and stop.
2. Call `kruize__getPerformanceOptimizedRecommendations` with `containerName` and `namespace` from the trigger. The result lists matches with `experiment_name`, `notifications`, `current` and `recommendation_terms`. Pick the match whose `experiment_name` exactly equals `{namespace}|{workload_kind}|{workload_name}|{container_name}` from the trigger.
3. Use only the `short_term` entry. Its `recommendation_engines.performance.config` is the recommended config; `current` is the current config. Both use `requests`/`limits` -> `cpu`/`memory` with `{amount, format}`; CPU is in cores and memory in bytes. If there is no `short_term` entry or no performance config in it, do not diagnose; say what is missing.
4. Confirm the scope is under-provisioned. Look in the container `notifications` and in `recommendation_engines.performance.notifications` for these codes:
   - under-provisioned: 323006 (CPU request), 323008 (CPU limit), 324005 (memory request), 324007 (memory limit)
   - over-provisioned: 323007, 323009, 324006, 324008
   If any over-provisioned code is present, or no under-provisioned code is present, do not diagnose; say which codes were found or missing.
5. Read the usage metrics from `short_term.plots`, if present: `plots.plots_data` maps a timestamp to `cpuUsage` and `memoryUsage`, each with `min`, `q1`, `median`, `q3`, `max` (numbers may arrive as strings; CPU in cores, memory in bytes). Across all timestamps take the smallest `min`, the median of the `median` values, and the largest `max`. If `plots` is missing, continue without metrics and say so in a finding; do not estimate them.
6. Work out the recommendation time as `monitoring_start_time` + `duration_in_hours` of the term. If it is older than the freshness window (default 24h), add a finding noting the staleness.
7. Record the tool call ids as evidence for subsequent findings.

## Notes
- `kruize__listAllRecommendations` is a fallback only. Use it when `kruize__getPerformanceOptimizedRecommendations` returns "No performance recommendations found" but the experiment exists, to check whether Kruize has produced any recommendation for that `experiment_name` yet. It returns raw data for every container and the result may be truncated, so never call it first. Read only the entry whose `experiment_name` exactly matches the trigger's `{namespace}|{workload_kind}|{workload_name}|{container_name}`, only its `short_term` entry, and only the `performance` engine. If the fallback returns a usable result, proceed with the diagnosis using that data (the validation rules accept results from either tool).
- Only use tools permitted by the agent's `mcp.allow_tools`.
- A result of `{"message": "No performance recommendations found ..."}` means there is nothing to diagnose; say so.
- Kruize does not return a model or scope field. The model is always `performance` and the term is always `short_term`. The scope is `under-provisioned` only when the notification codes above say so.
- Box plots are a Kruize preview feature (`plots` is off by default), so metrics may be missing.
- The `kruize__listAllExperiments` result may be truncated if it exceeds the agent's `max_result_bytes` (50 KB). If the target experiment is not found in a truncated result, note this in a finding and try `kruize__getPerformanceOptimizedRecommendations` anyway — the targeted call is not affected by the experiment list truncation.
