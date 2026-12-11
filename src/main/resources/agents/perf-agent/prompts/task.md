---
id: task
version: 1.0.0
inputs: [recommendation_trigger]
output_schema: ../schemas/output.schema.json
---

# Task
Investigate the under-provisioning trigger below using the available tools, following the skills in order.

## Steps
1. Use `fetch-kruize-recommendations` to call `kruize__listAllExperiments` to confirm the container's experiment exists (matching the full experiment name `{namespace}|{workload_kind}|{workload_name}|{container_name}` and the trigger's `cluster`), then `kruize__getPerformanceOptimizedRecommendations` for the target container and namespace. Use the `short_term` recommendation and its usage metrics (plots).
2. Use `collect-pod-logs` to call `kubernetes__pods_list_in_namespace`, `kubernetes__pods_get` and `kubernetes__pods_log` for the affected container, looking for OOMKilled events, GC overhead warnings and CPU throttling evidence.
3. Use `generate-diagnosis` to correlate the Kruize recommendation, its usage metrics, the pod status and the log evidence and produce the Performance Diagnosis JSON.
4. Validate: every recommended value must be >= the current value (no over-provisioning).

# Input
{{recommendation_trigger}}
