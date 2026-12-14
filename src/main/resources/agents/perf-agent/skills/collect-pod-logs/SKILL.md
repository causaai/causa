---
name: collect-pod-logs
description: Retrieves pod status and application logs for the affected container and filters them for OOMKilled, GC overhead and CPU throttling symptoms.
---

# Collect Pod Logs

## When to use
After fetching the Kruize recommendation, to find corroborating evidence of under-provisioning in the pod status and application logs.

## Steps
1. Call `kubernetes__pods_list_in_namespace` with `namespace` and `labelSelector` (the trigger's `selector_label`) to identify the pod for the target workload. Match the pod name to the workload name. Note: the Kubernetes MCP server must serve the trigger's cluster; if it does not, pod evidence will be from the wrong cluster.
2. Call `kubernetes__pods_get` with `name` and `namespace`. In the status of the target container read `restartCount` and `lastState.terminated` (`reason`, `exitCode`). `reason: OOMKilled` or `exitCode: 137` is OOMKilled evidence. Put these in `evidence.pod_status`.
3. Call `kubernetes__pods_log` with `name`, `namespace`, `container` and `tail` (default 100). If the container restarted, also call it with `previous: true`.
4. Redact sensitive content from the log output before processing: remove or mask lines containing tokens, passwords, API keys, credentials, certificates, or personal data (emails, IPs of end-users). Replace redacted values with `[REDACTED]`. If the entire log appears sensitive, record only that logs were present and contained performance indicators, without quoting them.
5. Filter the remaining log lines for performance-related indicators:
   - OOMKilled events or memory limit warnings
   - GC overhead warnings, G1 evacuation pauses, heap near-limit entries
   - CPU throttling evidence, event-loop delays
6. Record the filtered lines in `evidence.pod_logs_summary`. Copy them as they appear in the log (after redaction).
7. Record all tool call ids as evidence.

## Notes
- Only use tools permitted by the agent's `mcp.allow_tools`.
- If the pod is not found or the logs are empty, say so in a finding and lower `confidence`. The Kruize recommendation still stands without log evidence.
