---
name: fetch-kruize-recommendations
description: Retrieves Kruize recommendation JSON for a specific container experiment filtered by stability model, flex term, and under-provisioned scope.
---

# Fetch Kruize Recommendations

## When to use
At the start of every performance diagnosis, to get the Kruize recommendation data for the target container.

## Steps
1. Call `kruize.list_recommendations` with the experiment name constructed as `{namespace}|{workload_kind}|{workload_name}|{container_name}`, filtering for `recommendation_model=stability`, `term=flex`, `resource_scope=under-provisioned`.
2. Extract the current resource config (`requests.cpu`, `limits.cpu`, `requests.memory`, `limits.memory`) and the recommended config from the response.
3. Validate the `recommendation_timestamp` is within the freshness window (default 24h). If stale, flag in findings.
4. Record the call ID as evidence for subsequent findings.

## Notes
- Only use tools permitted by the agent's `mcp.allow_tools`.
- If no recommendations are returned, report INCONCLUSIVE.
- If the recommendation is stale (older than 24h), include a finding noting the staleness.
