# hello-world

Minimal agent created from `_template`. Greets a person by calling the `say_hello` tool of the sample `hello` MCP server.

- Input: `{ "name": "Ada", "language": "en", "request": "(none)" }` (`request` is optional free text)
- Output: `{ "greeting": "Hello, Ada! ...", "language": "en" }`
- Tool permissions (`agent.yaml`): `hello.say_hello` and `hello.list_*` are allowed. Everything else is blocked,
  and `*delete*`, `*exec*` and `*apply*` are denied even if allowed elsewhere.
- Validation (`rulesets/greeting.yml`): the greeting must come from a real `say_hello` call for the requested name
  (never called = `INCONCLUSIVE`, a result for someone else = `UNSUPPORTED`), must mention the name, and no write tool
  may have executed (`CONTRADICTED`). The response carries a `validation` object; see the platform README, section 4.
- LLM provider `vertex` is configured in `application.properties` and MCP server `hello` in `mcp.json`, not here.
