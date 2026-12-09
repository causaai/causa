Check for under-provisioned containers in namespace: {{namespace}} with label: {{label_selector}}

Your task:
1. Retrieve Kruize recommendations for containers matching the label selector.
2. Check the current pod status and resource configuration via Kubernetes MCP.
3. Compare current resource requests/limits against Kruize recommendations.
4. If a container is under-provisioned (observed peak > current request), generate a performance diagnosis.
5. Include current config, recommended config, delta summary, evidence metrics, and root cause explanation.

Return a structured Performance Diagnosis JSON with: issue_category, severity, target, kruize_context, resource_analysis, evidence, root_cause, recommended_action.
