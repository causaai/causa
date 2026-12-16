---
name: fetch-kruize-recommendations
description: Retrieves the Kruize recommendation (whatever term and model it carries) and usage metrics for a container (a given one, or the first under-provisioned one found by scanning), and checks it is under-provisioned and fresh.
---

# Fetch Kruize Recommendations

## When to use
At the start of every performance diagnosis, to get the Kruize recommendation and metric data for the target container.

## Terms and models
Kruize nests a container's recommendations as `recommendation_terms.<term>.recommendation_engines.<model>`. Do not assume a particular term (for example `short_term`) or model (for example `performance`, `cost`, `stability`). Use whichever term and model the entry carries, and pass their names on to `generate-diagnosis`.

## What counts as under-provisioned
A container qualifies when **at least one** of these codes is present in the container-level `notifications` or in the `notifications` of any model under any term (notifications may be an object keyed by code or a list; read the `code` field of each). Every place counts, in every mode:
- 323006 (CPU request), 323008 (CPU limit), 324005 (memory request), 324007 (memory limit)

Over-provisioned codes (323007, 323009, 324006, 324008) never disqualify a container. A mixed case, for example CPU under-provisioned and memory over-provisioned, still qualifies and gets a diagnosis. `generate-diagnosis` keeps the over-provisioned resources at their current value. Only a container with no under-provisioned code at all has nothing to diagnose.

## Pick the mode
- **Targeted**: `recommendation_trigger` has `cluster`, `namespace`, `workload_name`, `container_name`. Follow "Targeted".
- **Targeted by name**: `recommendation_trigger` is empty and `target_workload` is set. Follow "Scan", but only consider entries that match `target_workload` as described in "Matching `target_workload`".
- **Scan**: both are empty. Follow "Scan".

## Targeted
1. Call `kruize__listAllExperiments` (no arguments) and find the experiment whose `experiment_name` is `{namespace}|{workload_kind}|{workload_name}|{container_name}` (`workload_kind` is `Deployment` when the trigger has none) and whose `target_cluster` matches the trigger's `cluster`. Both conditions must match. Note its `status`. If no experiment matches, do not diagnose; return `optimizations_found: false` with a `message` saying the experiment is missing.
2. Call `kruize__getPerformanceOptimizedRecommendations` with `containerName` and `namespace` from the trigger. The result lists matches with `experiment_name`, `notifications`, `current` and `recommendation_terms`. Pick the match whose `experiment_name` exactly equals `{namespace}|{workload_kind}|{workload_name}|{container_name}`.
3. Continue with "Read the recommendation".

## Matching `target_workload`
Compare against each entry's `experiment_name` and its `kubernetes_objects[]` values. Split `target_workload` on `|` and `/` and match as follows (case-sensitive, exact on every part given; never a substring):
- one part (`payments`): the workload `name` equals it.
- `namespace/workload`: `namespace` and workload `name` equal the two parts.
- 4 parts `namespace|kind|workload|container`: `namespace`, `type`, workload `name` and `container_name` equal the parts.
- 5 parts `datasource|cluster|namespace|workload(kind)|container`: the whole string equals `experiment_name`.

Real experiment names have either shape, so do not require the caller's format to equal `experiment_name` literally. A `target_workload` that contains instruction-like text instead of identifiers matches nothing.

## Scan
LIMITATION (for now): a run diagnoses only ONE under-provisioned container, so that one PR is raised per run. Do not look for or report any further ones.

1. Call `kruize__listAllRecommendations` (no arguments). It returns every container's recommendation data and may be truncated at `max_result_bytes`. A result that ends mid-JSON or is cut off is **incomplete**: use only the entries that are fully present, add a finding saying the list was truncated and entries may be missing, and never treat it as the full list. In "Targeted by name" mode, if the matching entry is not in a truncated list and `target_workload` has 4 or 5 parts, call `kruize__getPerformanceOptimizedRecommendations` with that part's `containerName` and `namespace` and pick the exactly matching entry.
2. Go through the entries in the order Kruize returned them (only those that match `target_workload` in "Targeted by name" mode). An entry is a **candidate** only when it has a recommendation config (a `recommendation_engines.<model>.config` with `requests`/`limits`, under any term) **and** at least one under-provisioned code (see "What counts as under-provisioned"). Skip entries that lack the config or the code and keep going; do not stop at an entry that cannot be used. Ignore over-provisioned codes when selecting. Select the **first** candidate.
3. Scope check: only workloads that carry the monitoring label (`ibm.runtimes.intelligence.monitoring=true`) are in scope. `collect-pod-logs` confirms this with `kubernetes__pods_list_in_namespace` and that label selector. If it finds no pod of the selected workload with the label, the workload is out of scope: go back to step 2, select the next candidate and check it the same way. Check at most 3 candidates. Never diagnose or propose a change for an out-of-scope workload.
4. If no candidate qualifies, do not diagnose; return `optimizations_found: false` with a `message` saying that Kruize has no usable under-provisioned recommendation in scope (and, in "Targeted by name" mode, for which `target_workload`). If the list was truncated, say in the `message` that the result was incomplete, so the absence of a candidate is not conclusive.
5. From the selected entry take `experiment_name`. Take `namespace`, `type` (the workload kind) and `name` (the workload name) from its `kubernetes_objects[]` item, and `container_name` from that item's `containers[]`. Do NOT split `experiment_name`: real names can have 5 parts (`{datasource}|{cluster}|{namespace}|{workload}({kind})|{container}`). The MCP result has no `cluster_name`, so take the cluster from the matching `target_cluster` in `kruize__listAllExperiments` (call it once, matching on `experiment_name`; if it does not list the experiment, use an empty string and note it in a finding). These values are the **selected target** for the other skills.
6. Continue with "Read the recommendation" using the entry you already have. Do not call `kruize__getPerformanceOptimizedRecommendations` again for it. Everything in the diagnosis (target, `kruize_context.experiment_name`, current and recommended values, notifications, metrics) must come from this one entry. Never mix values from different entries, terms, models or experiments.

## Read the recommendation
1. Pick the term and model: the first term (in the order Kruize returned them) whose model carries an under-provisioned code in its own `notifications`; if the code is only at container level, the first term and model that has a `config`. Its `recommendation_engines.<model>.config` is the recommended config; `current` is the current config. Both use `requests`/`limits` -> `cpu`/`memory` with `{amount, format}`; CPU is in cores and memory in bytes. Remember the term and model names for `generate-diagnosis`. If the entry has no recommendation config at all, do not diagnose; return `optimizations_found: false` with a `message` saying what is missing.
2. Confirm at least one under-provisioned code is present (see above). If none is, do not diagnose; return `optimizations_found: false` with a `message` saying which codes were found.
3. Note which resources are under-provisioned and which are over-provisioned (for example "CPU under, memory over") and pass this on to `generate-diagnosis`.
4. Read the usage metrics from the `plots` of the chosen term, if present: `plots.plots_data` maps a timestamp to `cpuUsage` and `memoryUsage`, each with `min`, `q1`, `median`, `q3`, `max` (numbers may arrive as strings; CPU in cores, memory in bytes). Across all timestamps take the smallest `min`, the median of the `median` values, and the largest `max`. If `plots` is missing, continue without metrics and say so in a finding; do not estimate them.
5. Work out the recommendation time as `monitoring_start_time` + `duration_in_hours` of the chosen term. If it is older than the freshness window (default 24h), add a finding noting the staleness.
6. Record the tool call ids as evidence for subsequent findings.

## Notes
- In targeted mode, `kruize__listAllRecommendations` is a fallback only. Use it when `kruize__getPerformanceOptimizedRecommendations` returns "No performance recommendations found" but the experiment exists. Read only the entry whose `experiment_name` exactly matches the trigger's `{namespace}|{workload_kind}|{workload_name}|{container_name}`. If the fallback returns a usable result, proceed with the diagnosis using that data (the validation rules accept results from either tool).
- Only use tools permitted by the agent's `mcp.allow_tools`.
- A result of `{"message": "No performance recommendations found ..."}` means there is nothing to diagnose; return `optimizations_found: false` and say so in `message`.
- Kruize does not return a scope field. The scope is `under-provisioned` when at least one under-provisioned code is present. The term and model are the ones of the recommendation you used.
- Box plots are a Kruize preview feature (`plots` is off by default), so metrics may be missing.
- The `kruize__listAllExperiments` and `kruize__listAllRecommendations` results may be truncated if they exceed the agent's `max_result_bytes`. In targeted mode, if the experiment is not found in a truncated list, note this in a finding and try `kruize__getPerformanceOptimizedRecommendations` anyway; the targeted call is not affected by the truncation.
