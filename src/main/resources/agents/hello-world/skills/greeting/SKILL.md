---
name: greeting
description: Produce a short, friendly greeting for a named person in a given language, using the hello MCP server.
---

# Greeting

## When to use
Whenever the input contains a `name` to greet.

## Steps
1. Call `hello__say_hello` with `{"name": "<name>"}`.
2. Use the returned text as the basis of the greeting; translate it if `language` is not English.
3. Return `{ "greeting": "...", "language": "..." }`.

## Notes
- Only the tools listed for this agent are available. Never ask for or retry a tool that was reported as blocked.
