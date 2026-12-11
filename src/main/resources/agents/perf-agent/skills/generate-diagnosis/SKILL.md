---
name: generate-diagnosis
description: Correlates the Kruize recommendation, Kruize usage metrics, pod status and pod logs to produce the final Performance Diagnosis JSON.
---

# Generate Diagnosis

## When to use
After the fetch-kruize-recommendations and collect-pod-logs skills have run.

## Steps
1. **Fill `evidence.kruize_metrics`** from the Kruize plots: `datapoints`, `cpu_usage_cores` and `memory_usage_mib` (each with `min`, `median`, `max`; bytes divided by 1,048,576), `peak_cpu_vs_limit_percent` (max CPU / current CPU limit x 100) and `peak_memory_vs_limit_percent` (max memory / current memory limit x 100). Leave `kruize_metrics` out if Kruize returned no plots.
2. **Determine severity**:
   - `CRITICAL`: OOMKilled seen (pod status or logs), or peak memory is at least 95% of the memory limit
   - `HIGH`: peak memory at least 85% of the limit, peak CPU at least 90% of the CPU limit, or the logs show CPU throttling or GC pressure
   - `MEDIUM`: at least one resource is flagged under-provisioned and something else corroborates it
   - `LOW`: flagged under-provisioned only
3. **Fill `kruize_context`**: `experiment_name` from the result, `selector_label` from the trigger, `recommendation_model` = `performance`, `term` = `short_term`, `resource_scope` = `under-provisioned`, `recommendation_timestamp` = `monitoring_start_time` + `duration_in_hours`.
4. **Build `resource_analysis`**: `current_config` from `current`, `recommended_config` from `recommendation_engines.performance.config`, converted to `250m` / `256Mi` style strings. Compute `delta_summary` for each resource as a signed change, e.g. "+350m (+140%)".
5. **Compose `root_cause`** from the evidence: which resources Kruize flags as under-provisioned, what the usage metrics show, and which symptoms the pod status and logs show.
6. **Build `recommended_action`** with `action_type: UPDATE_K8S_RESOURCES` and `patch_values` from the recommended config.
7. **Validate no over-provisioning**: compute each delta from Kruize's raw `current` and `recommended_config` values (not from the model's own text). Every recommended value must be >= the corresponding current value. If any is lower, do not produce a diagnosis; state the contradiction. Write the deltas into `delta_summary` as signed strings (e.g. `"+350m (+140%)"` or `"+0 (0%)"` when unchanged). A negative `delta_summary` value is treated by validation as a violation.
8. **Assemble** the full Performance Diagnosis JSON per the output schema, with every finding citing tool call ids. `evidence.kruize_notifications` lists the Kruize notification codes and messages that flagged the resources.

## Notes
- The `diagnosis_id` format is `perf-diag-YYYYMMDD-NNN` where NNN is a 3-digit random number (e.g. `perf-diag-20261209-847`). Generate it from the current date and a random 3-digit suffix to avoid collisions across concurrent requests.
- The `agent` field is always `"performance-agent"`.
- `confidence` should reflect the completeness of evidence: 0.9+ if the metrics, pod status and logs corroborate the Kruize recommendation, 0.7-0.9 if metrics or logs are missing, below 0.7 if key data is missing.
