---
id: task
version: 1.0.0
inputs: [recommendation_trigger]
output_schema: ../schemas/output.schema.json
---

# Task
Investigate the under-provisioning trigger below using the available tools, following the skills in order.

## Steps
1. Use `fetch-kruize-recommendations` to retrieve the Kruize recommendation JSON for the target container.
2. Use `collect-runtime-metrics` to gather Jafra/Kruize metrics (CPU throttling %, memory RSS peak, GC pause times, JVM heap usage).
3. Use `collect-pod-logs` to retrieve recent pod logs for the affected container, looking for OOMKilled events, GC overhead warnings, CPU throttling evidence.
4. Use `generate-diagnosis` to correlate all evidence and produce the Performance Diagnosis JSON.
5. Validate: every recommended value must be >= the current value (no over-provisioning).

# Input
{{recommendation_trigger}}
