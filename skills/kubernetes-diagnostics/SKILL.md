---
name: kubernetes-diagnostics
description: Diagnose failing Kubernetes workloads using pod status, events and logs.
---

# Kubernetes diagnostics

1. List the pods of the workload and note any that are not Running.
2. Read events for those pods.
3. Read logs of the failing container, last 200 lines.
4. Report the most likely cause and quote the evidence line.
