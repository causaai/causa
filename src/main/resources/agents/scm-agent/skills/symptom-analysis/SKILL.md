---
name: symptom-analysis
description: Work back from the final symptom (OOM kill, restarts, latency, errors) to every mechanism in the repository that can cause it, then classify each finding.
---

# Symptom analysis

The RCA explains the symptom from runtime data only. Here you ask the question again with the code and configuration
in front of you: **what in this repository can produce the final symptom?** Consider each category below. For each
candidate, find where it is in code/config, what controls it, and its value in every deployment variant.

## Memory: OOM kill, restarts, heap pressure
- **Growth**: caches or collections that only grow (especially static ones), buffers sized by input or load,
  objects retained per request/transaction, unclosed resources, listeners or threads never released.
- **Sizing**: heap settings (`-Xmx`, `MaxRAMPercentage`/`InitialRAMPercentage`) vs the container memory limit.
  Non-heap memory must fit in what remains: thread stacks (max threads × stack size), metaspace, code cache,
  direct/native buffers, GC overhead. A heap that may take most of the limit leads to the container being killed
  **without** any Java OutOfMemoryError in the logs.
- **Pools**: thread pools, connection pools and queues, with their max sizes.
- **Platform behaviour**: liveness probe thresholds and periods (how long an unhealthy pod runs before a restart),
  resource requests/limits, replica count, restart policy.

## Latency, timeouts, errors
- Artificial delays and slow paths, pool exhaustion, retries/timeouts, synchronous calls in hot paths,
  probe timeouts that are too short.

## Fault-injection and feature switches (always check)
- List every switch (env vars, config keys, flags). For each one: what the code does when it is on, its default, and
  its value in **every** config file, manifest, overlay and script.
- On in a variant that deploys the affected workload, and it explains the symptom → **fix now**: turn it off in that
  configuration (never delete the mechanism from code).
- Off everywhere in the repository → **flag**: "the live environment may override this; check its actual value there."

## Classify
| Class | When | Action |
|---|---|---|
| fix now | evidence in code/config, or a labelled temporary mitigation | commit (permanent or temporary) |
| flag | plausible but not evidenced, or depends on the live environment | list in the PR, no change |
| ruled out | checked and cannot cause the symptom | list in the PR with the reason |

Record the result in NOTES as a table: `mechanism → location → value per variant → class → reason`.
