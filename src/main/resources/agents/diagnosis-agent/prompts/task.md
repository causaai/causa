---
id: task
version: 1.0.0
inputs: [alert_id, alert_name, severity, alert_timestamp, cluster, namespace, pod_name, container_name, workload_name, workload_type, annotations]
output_schema: ../schemas/output.schema.json
---

# Task
Perform a root cause analysis for the alert below. The alert is all you are given: no pod status, events, logs, metrics or profiler data come with it. First collect the evidence yourself with the allowed tools, following the skills (`kubernetes-diagnostics`, `prometheus-diagnostics`, `async-profiler-diagnostics`), then classify the anomaly and write the analysis.

Collect, using the identifiers from the alert:
1. Pod status, pod events and container logs for the pod, including the previous container's logs when the pod has restarted.
2. Prometheus memory working set at the alert time and over the 15 minutes before it.
3. Async-profiler (Jafra) data for the pod, if it is registered there.

Then:
1. Classify `anomaly_type` using the classification rules.
2. Identify the root cause as a causal chain: trigger, escalation, critical event. Connect logs, metrics, events and profiler data.
3. List `evidences` (exact values, timestamps, verbatim log quotes, with the tool each came from) and `supporting_logs` (verbatim log lines, or "No direct supporting logs present").
4. Write exactly three recommendations.

Fill the text fields as follows:
- `issue_title`: concise summary, max 100 characters.
- `issue_summary`: 1-2 sentences in plain everyday language, no jargon. Example: "The app ran out of memory and crashed because it was handling more data than configured."
- `issue_description`: NON-TECHNICAL, 2-4 sentences. Avoid the words GC, JVM, heap, OOM, pod, container, Kubernetes.
- `technical_description`: DETAILED technical analysis, 6-10 sentences: memory values, GC behavior, allocation patterns, heap pools, container limits. Reference all available signals.
- `root_cause`: 4-6 sentences.
- `confidence_summary.summary_text`: 2-4 sentences justifying the score, which signals were strong or missing, and how complete the evidence chain is.
- `llm_notes`: 3-7 sentences: which signals were available, the step-by-step analysis, corroboration, key decisions, ambiguities, alternative theories ruled out, and any tool that returned no data.

# Alert
- Alert id: {{alert_id}}
- Alert name: {{alert_name}}
- Severity: {{severity}}
- Fired at: {{alert_timestamp}}
- Cluster: {{cluster}}
- Namespace: {{namespace}}
- Pod: {{pod_name}}
- Container: {{container_name}}
- Workload: {{workload_name}} ({{workload_type}})
- Annotations: {{annotations}}
