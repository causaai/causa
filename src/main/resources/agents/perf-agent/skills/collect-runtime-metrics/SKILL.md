---
name: collect-runtime-metrics
description: Gathers CPU, memory, JVM, and GC performance metrics from Jafra and Kruize MCPs for the target container.
---

# Collect Runtime Metrics

## When to use
After fetching Kruize recommendations, to collect supporting metric evidence that corroborates under-provisioning.

## Steps
1. Call `jafra.get_jvm_metrics` for the target container to retrieve JVM heap usage percentage, GC pause time (p99), and GC overhead.
2. Call `kruize.get_experiment_results` for the same experiment to retrieve CPU throttling percentage, memory RSS peak, and memory utilization percentage.
3. Combine all metrics into the `evidence.kruize_jafra_metrics` structure in the output.
4. Record all call IDs as evidence.

## Notes
- Only use tools permitted by the agent's `mcp.allow_tools`.
- If a specific metric is unavailable (tool returns nothing or errors), set its value to `null` and note it as INCONCLUSIVE in findings.
