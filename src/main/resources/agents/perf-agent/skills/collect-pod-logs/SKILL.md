---
name: collect-pod-logs
description: Retrieves and filters application pod logs for performance-related symptoms such as OOMKilled, GC overhead, and CPU throttling.
---

# Collect Pod Logs

## When to use
After collecting runtime metrics, to find corroborating evidence of under-provisioning in application logs.

## Steps
1. Call `kubernetes.list_pods` with the target namespace and label selector (`ibm.runtimes.monitoring=true`) to identify the pod name for the target workload.
2. Call `kubernetes.get_pod_logs` for the identified pod and container, requesting recent log lines (last 100 lines or since the recommendation time window).
3. Filter log lines for performance-related indicators:
   - OOMKilled events or memory limit warnings
   - GC overhead warnings, G1 evacuation pauses, heap near-limit entries
   - CPU throttling evidence, event-loop delays
4. Record filtered log lines into `evidence.pod_logs_summary`.
5. Record all call IDs as evidence.

## Notes
- Only use tools permitted by the agent's `mcp.allow_tools`.
- If pod logs are empty or the pod is not found, report INCONCLUSIVE.
