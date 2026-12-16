# Performance Agent (`performance-agent`)

Monitors Kruize recommendations for under-provisioned containers and generates a Performance Diagnosis JSON.

The agent id is `performance` (the id DEMO_2 calls); the folder is `agents/perf-agent`.

## Modes
- **Targeted**: `recommendation_trigger` has `cluster`, `namespace`, `workload_name`, `container_name`. Looks at that container only.
- **Targeted by name**: `target_workload` is set (from the orchestrator's `causa.orchestrator.performance-agent.target-workloads`; a workload name, `namespace/workload`, or a full experiment name). Only matching experiments are considered.
- **Scan**: both are empty (a poll with no workloads configured). The agent reads all Kruize recommendations (`listAllRecommendations`) and takes the first one that is under-provisioned.

A container qualifies when at least one under-provisioned code (323006, 323008, 324005, 324007) is present. Mixed cases (e.g. CPU under, memory over) count: over-provisioned resources stay at their current value and only the under-provisioned ones are raised.

**Limitation (for now): one recommendation per run.** A scan diagnoses a single container, used to raise a single PR. Other workloads are not reported.

## Output
`optimizations_found: true` plus the full diagnosis, or `optimizations_found: false` plus a `message` when there is nothing to do. DEMO_2 ends as `NO_ACTION` on false (`continueWhen: optimizations_found`).

The agent is read-only. It does not create GitHub issues; the Orchestration Agent does that with the diagnosis this agent returns.

## Directory structure
agent.yaml              Agent spec (trigger, LLM, MCP config, validation)
prompts/                system.md (role & rules), task.md (investigation steps)
skills/                 3 skills: fetch recommendations, collect logs, generate diagnosis
rulesets/               under-provisioning.yml (validation rules over the tool-call trace); no-optimizations.yml (TEMPORARY, for optimizations_found=false, see its header)
schemas/                input.schema.json, output.schema.json (Performance Diagnosis JSON)
evals/case-001/         Eval case for a Quarkus app under-provisioned on CPU and memory

## Skills
1. **fetch-kruize-recommendations** — Confirms the experiment exists, gets the Kruize recommendation (whatever term and model it carries) and its usage metrics (plots), and checks that it is under-provisioned and fresh
2. **collect-pod-logs** — Gets the pod status (OOMKilled, restarts) and filters pod logs for performance symptoms
3. **generate-diagnosis** — Correlates the Kruize recommendation and log evidence into the Performance Diagnosis JSON

## MCP tools (read-only, default-deny)
| Server       | Tools allowed                                                                            |
|--------------|------------------------------------------------------------------------------------------|
| `kruize`     | `listAllExperiments`, `getPerformanceOptimizedRecommendations`, `listAllRecommendations` |
| `kubernetes` | `pods_list_in_namespace`, `pods_get`, `pods_log`                                         |

The agent does not assume a Kruize term or model: it uses whichever `recommendation_terms.<term>.recommendation_engines.<model>` an under-provisioned container carries.

Server URLs are set in `src/main/resources/mcp.json` (`KRUIZE_MCP_URL`, `KUBERNETES_MCP_URL`).

## Notes and limits
- `kruize.getCostOptimizedRecommendations` and `kruize.getIdleWorkloads` are not allowed: the cost engine can recommend lowering resources and idle workloads are the opposite of under-provisioning.
- `listAllExperiments` confirms the experiment exists. `listAllRecommendations` is a fallback that returns every container's data and may be truncated at `max_result_bytes`, so the skill avoids it unless the targeted call finds nothing.
- Kruize reports CPU in cores and memory in bytes; the agent converts them to `250m` / `256Mi` in the diagnosis.
- Usage metrics (CPU and memory min/median/max) come from the `plots` of the chosen Kruize recommendation term. Kruize box plots are a preview feature and off by default, so the diagnosis leaves `evidence.kruize_metrics` out when they are missing.
- Under-provisioning is read from Kruize notification codes (323006, 323008, 324005, 324007). At least one under-provisioned code is enough. Over-provisioned codes (323007, 323009, 324006, 324008) do not fail validation, but a negative change in the diagnosis' `delta_summary` makes the ruleset return CONTRADICTED.
- The validation engine cannot check the 24h freshness window or "recommended >= current". The skills apply both checks.
- The trigger is `manual`: the Orchestration Agent calls performance-agent periodically, so this agent has no scheduler of its own.
- Validation thresholds are 0.5 / 0.3 and `require_citations` is false, because the runtime records the model's own tool-call ids rather than `call#N`.
- Prompts and skills name tools as the model sees them (`kruize__getPerformanceOptimizedRecommendations`); `agent.yaml` uses `kruize.getPerformanceOptimizedRecommendations`.
- The default `selector_label` is `ibm.runtimes.intelligence.monitoring=true`, the label used by Kruize Optimizer's bulk jobs and the `collect-pod-logs` skill's pod selector.

## Usage
causa build-agent agents/performance-agent     # validate, build, dry-run
causa pack-configmap agents/            # package for deployment
