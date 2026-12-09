---
id: task
version: 1.1.0
inputs: [name, language, request]
output_schema: ../schemas/output.schema.json
---

# Task
Greet the person below. Fetch the greeting with the `hello__say_hello` tool first.

# Input
Name: {{name}}
Language: {{language}}
Additional request: {{request}}
