# Agent template

Copy this folder to create an agent: `causa new-agent <id>`.

```text
agent.yaml              spec (fully commented; may declare params / extends)
prompts/                system.md, task.md (Markdown + YAML frontmatter)
skills/example-skill/   SKILL.md
rulesets/example.yml    probes and declarative signals
schemas/                input.schema.json, output.schema.json
evals/case-001/         input.json, trace.json, fake-llm.json (optional), expected.json
```

## Steps
1. Set `id`, `description`, `trigger`, `mcp` allowlist and `llm.provider` in `agent.yaml`.
2. Write the prompts and skills. The LLM fetches its own context through allowed MCP tools.
3. Define the output schema and rulesets used for validation.
4. Add eval cases (recorded trace plus expected verdict).
5. `causa build-agent agents/<id>` to validate, build and dry-run.
6. `causa pack-configmap agents/` and `kubectl apply` to deploy.

## Rules
- No secret values in any file, only references such as `${secret:NAME}`.
- LLM credentials are managed in the global configuration (`config/llm-providers.yml`); the agent only names a provider.
- MCP servers and credentials are defined in `shared/mcp/mcp.json`; the agent selects them by name.
