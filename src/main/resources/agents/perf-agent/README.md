# Performance Agent (`perf-agent`)

Monitors Kruize recommendations for under-provisioned containers and generates a Performance Diagnosis JSON.

## Directory structure
agent.yaml              Agent spec (trigger, MCP config, validation)
prompts/                system.md (role & rules), task.md (investigation steps)
skills/                 4 skills: fetch recommendations, collect metrics, collect logs, generate diagnosis
rulesets/               under-provisioning.yml (validation probes and rules)
schemas/                input.schema.json, output.schema.json (Performance Diagnosis JSON)
evals/case-001/         Eval case for a Quarkus app under-provisioned on CPU and memory

## Skills
1. **fetch-kruize-recommendations** — Retrieves Kruize recommendation JSON (stability model, flex term)
2. **collect-runtime-metrics** — Gathers CPU/memory/JVM/GC metrics from Jafra and Kruize MCPs
3. **collect-pod-logs** — Retrieves and filters pod logs for performance symptoms
4. **generate-diagnosis** — Correlates evidence into the Performance Diagnosis JSON

## Usage
causa build-agent agents/perf-agent     # validate, build, dry-run
causa pack-configmap agents/            # package for deployment
