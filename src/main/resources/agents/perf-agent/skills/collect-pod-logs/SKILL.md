---
name: collect-pod-logs
description: Retrieves pod status and application logs for the affected container and filters them for OOMKilled, GC overhead and CPU throttling symptoms.
---

# Collect Pod Logs

## When to use
After fetching the Kruize recommendation, to find corroborating evidence of under-provisioning in the pod status and application logs.

## Steps
1. Call `kubernetes__pods_list_in_namespace` with `namespace` and `labelSelector` (the trigger's `selector_label`, or `ibm.runtimes.intelligence.monitoring=true` when there is none) to identify the pod for the target workload. In scan mode use the namespace and workload of the selected target from `fetch-kruize-recommendations`. Match the pod name to the workload name. If no labeled pod of the selected workload is found, the workload is out of scope: in scan mode tell `fetch-kruize-recommendations` to move on to its next candidate (its "Scope check"), and in the other modes return `optimizations_found: false` with a `message`. Note: the Kubernetes MCP server must serve the target's cluster, and the tools cannot confirm it. If the selected target's cluster is empty, add a finding that the cluster could not be matched and lower `confidence` by at least 0.1. Never use pod data that clearly belongs to another cluster.
2. Call `kubernetes__pods_get` with `name` and `namespace`. In the status of the target container read `restartCount` and `lastState.terminated` (`reason`, `exitCode`). `reason: OOMKilled` or `exitCode: 137` is OOMKilled evidence. Put these in `evidence.pod_status` using only these keys: `phase`, `restart_count`, `last_termination_reason`, `last_exit_code`, `oom_killed` (boolean). Any other key fails output validation.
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
