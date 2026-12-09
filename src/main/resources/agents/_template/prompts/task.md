---
id: task
version: 1.0.0
inputs: [alert]
output_schema: ../schemas/output.schema.json
---

# Task
Investigate the input below with the available tools, starting with the skill that matches its type.
Describe the investigation steps here. Do not put pre-fetched context in this prompt.

# Input
{{alert}}
