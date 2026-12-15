---
name: fetch-kruize-recommendations
description: Retrieves the Kruize short-term performance recommendation and usage metrics for a container (a given one, or the first under-provisioned one found by scanning), and checks it is under-provisioned and fresh.
---

# Fetch Kruize Recommendations

## When to use
At the start of every performance diagnosis, to get the Kruize recommendation and metric data for the target container.

## What counts as under-provisioned
A container qualifies when **at least one** of these codes is present in the container `notifications` or in `recommendation_engines.performance.notifications`:
- 323006 (CPU request), 323008 (CPU limit), 324005 (memory request), 324007 (memory limit)

Over-provisioned codes (323007, 323009, 324006, 324008) never disqualify a container. A mixed case, for example CPU under-provisioned and memory over-provisioned, still qualifies and gets a diagnosis. `generate-diagnosis` keeps the over-provisioned resources at their current value. Only a container with no under-provisioned code at all has nothing to diagnose.

## Pick the mode
- **Targeted**: `recommendation_trigger` has `cluster`, `namespace`, `workload_name`, `container_name`. Follow "Targeted".
- **Targeted by name**: `recommendation_trigger` is empty and `target_workload` is set. Follow "Scan", but only consider experiments whose `experiment_name` matches `target_workload` (a workload name, `namespace/workload`, or a full `namespace|kind|workload|container`).
- **Scan**: both are empty. Follow "Scan".

## Targeted
1. Call `kruize__listAllExperiments` (no arguments) and find the experiment whose `experiment_name` is `{namespace}|{workload_kind}|{workload_name}|{container_name}` (`workload_kind` is `Deployment` when the trigger has none) and whose `target_cluster` matches the trigger's `cluster`. Both conditions must match. Note its `status`. If no experiment matches, do not diagnose; return `optimizations_found: false` with a `message` saying the experiment is missing.
2. Call `kruize__getPerformanceOptimizedRecommendations` with `containerName` and `namespace` from the trigger. The result lists matches with `experiment_name`, `notifications`, `current` and `recommendation_terms`. Pick the match whose `experiment_name` exactly equals `{namespace}|{workload_kind}|{workload_name}|{container_name}`.
3. Continue with "Read the recommendation".

## Scan
LIMITATION (for now): a run diagnoses only ONE under-provisioned container, so that one PR is raised per run. Do not look for or report any further ones.

1. Call `kruize__listAllRecommendations` (no arguments). It returns every container's recommendation data and may be truncated at `max_result_bytes`; if it is, say so in a finding.
2. Go through the entries in the order Kruize returned them (only the `target_workload` matches in "Targeted by name" mode). For each entry use only the `short_term` entry and its `performance` engine. Select the **first** entry that has at least one under-provisioned code. Ignore over-provisioned codes when selecting.
3. If no entry qualifies, do not diagnose; return `optimizations_found: false` with a `message` saying that Kruize has no under-provisioned recommendation (and, in "Targeted by name" mode, for which `target_workload`).
4. From the selected entry take `experiment_name`. Take `namespace`, `type` (the workload kind) and `name` (the workload name) from its `kubernetes_objects[]` item, and `container_name` from that item's `containers[]`. Do NOT split `experiment_name`: real names can have 5 parts (`{datasource}|{cluster}|{namespace}|{workload}({kind})|{container}`). The MCP result has no `cluster_name`, so take the cluster from the matching `target_cluster` in `kruize__listAllExperiments` (call it once, matching on `experiment_name`; if it does not list the experiment, use an empty string and note it in a finding). These values are the **selected target** for the other skills.
5. Continue with "Read the recommendation" using the entry you already have. Do not call `kruize__getPerformanceOptimizedRecommendations` again for it.

## Read the recommendation
1. Use only the `short_term` entry. Its `recommendation_engines.performance.config` is the recommended config; `current` is the current config. Both use `requests`/`limits` -> `cpu`/`memory` with `{amount, format}`; CPU is in cores and memory in bytes. If there is no `short_term` entry or no performance config in it, do not diagnose; return `optimizations_found: false` with a `message` saying what is missing.
2. Confirm at least one under-provisioned code is present (see above). If none is, do not diagnose; return `optimizations_found: false` with a `message` saying which codes were found.
3. Note which resources are under-provisioned and which are over-provisioned (for example "CPU under, memory over") and pass this on to `generate-diagnosis`.
4. Read the usage metrics from `short_term.plots`, if present: `plots.plots_data` maps a timestamp to `cpuUsage` and `memoryUsage`, each with `min`, `q1`, `median`, `q3`, `max` (numbers may arrive as strings; CPU in cores, memory in bytes). Across all timestamps take the smallest `min`, the median of the `median` values, and the largest `max`. If `plots` is missing, continue without metrics and say so in a finding; do not estimate them.
5. Work out the recommendation time as `monitoring_start_time` + `duration_in_hours` of the term. If it is older than the freshness window (default 24h), add a finding noting the staleness.
6. Record the tool call ids as evidence for subsequent findings.

## Notes
- In targeted mode, `kruize__listAllRecommendations` is a fallback only. Use it when `kruize__getPerformanceOptimizedRecommendations` returns "No performance recommendations found" but the experiment exists. Read only the entry whose `experiment_name` exactly matches the trigger's `{namespace}|{workload_kind}|{workload_name}|{container_name}`, only its `short_term` entry, and only the `performance` engine. If the fallback returns a usable result, proceed with the diagnosis using that data (the validation rules accept results from either tool).
- Only use tools permitted by the agent's `mcp.allow_tools`.
- A result of `{"message": "No performance recommendations found ..."}` means there is nothing to diagnose; return `optimizations_found: false` and say so in `message`.
- Kruize does not return a model or scope field. The model is always `performance` and the term is always `short_term`. The scope is `under-provisioned` when at least one under-provisioned code is present.
- Box plots are a Kruize preview feature (`plots` is off by default), so metrics may be missing.
- The `kruize__listAllExperiments` and `kruize__listAllRecommendations` results may be truncated if they exceed the agent's `max_result_bytes`. In targeted mode, if the experiment is not found in a truncated list, note this in a finding and try `kruize__getPerformanceOptimizedRecommendations` anyway; the targeted call is not affected by the truncation.
