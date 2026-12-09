Read GitHub issue at: {{issue_url}}

The issue contains a diagnosis JSON describing a production problem.

Your task:
1. Read the diagnosis from the issue body.
2. Access the source repository at: {{repo_url}}
3. Identify the files related to the diagnosed root cause.
4. Propose {{change_type}} changes that address the root cause.
5. Return your proposed changes as a unified diff with reasoning.

Return JSON with: changes (the diff), reasoning (why), summary (one-line), file_count, files_changed.
