---
name: generate-diagnosis
description: Correlates Kruize recommendations, runtime metrics, and pod logs to produce the final Performance Diagnosis JSON.
---

# Generate Diagnosis

## When to use
After all evidence is collected from the fetch-kruize-recommendations, collect-runtime-metrics, and collect-pod-logs skills.

## Steps
1. **Determine severity** based on these thresholds:
   - `CRITICAL`: CPU throttling > 60% OR memory utilization > 95%
   - `HIGH`: CPU throttling > 30% OR memory utilization > 85%
   - `MEDIUM`: CPU throttling > 10% OR memory utilization > 70%
   - `LOW`: all metrics below the above thresholds
2. **Compute `delta_summary`** by comparing `current_config` vs `recommended_config` for each resource (e.g., "+350m (+140%)").
3. **Compose `root_cause`** string from the evidence — summarize which resources are under-provisioned and what symptoms were observed.
4. **Build `recommended_action`** with `action_type: UPDATE_K8S_RESOURCES` and `patch_values` from the Kruize recommended config.
5. **Validate no over-provisioning**: every recommended value must be >= the corresponding current value. If any recommended value is lower, flag a CONTRADICTED finding and do not proceed.
6. **Assemble** the full Performance Diagnosis JSON per the output schema, including all findings with evidence citations.

## Notes
- The `diagnosis_id` format is `perf-diag-YYYYMMDD-NNN` where NNN is a zero-padded sequence number.
- The `agent` field is always `"performance-agent"`.
- `confidence` should reflect the completeness of evidence: 0.9+ if all metrics and logs corroborate, 0.7-0.9 if some are missing, below 0.7 if key data is INCONCLUSIVE.
