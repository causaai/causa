---
name: example-skill
description: Replace with what this skill does and when the agent should use it.
---

# Example skill

## When to use
Describe the situations or input types that call for this skill.

## Steps
1. Call `<server>.<tool>` with the identifiers taken from the input.
2. Compare the result with the expected signal.
3. Record the call id as evidence for the finding.

## Notes
- Only use tools permitted by the agent's `mcp.allow_tools`.
- Report INCONCLUSIVE when a required call returns nothing.
