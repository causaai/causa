---
name: repo-navigation-mcp
description: Explore a repository through GitHub MCP without a shell, letting the observed signals guide where to look.
---

# Navigating a repository through GitHub MCP

You have no `ls`, `grep` or `find`. Use these instead:

| Need | Tool |
|---|---|
| `ls dir` | `github__get_file_contents` with `path: "<dir>"` (`""` for the root) and `ref`. Returns entries with `name`, `path`, `type` |
| `cat file` | `github__get_file_contents` with `path: "<file>"` and `ref` |
| `grep` | `github__search_code` with `query: "<term> repo:<owner>/<repo>"` |
| history of a file | `github__list_commits` with `path` |

`github__search_code` covers only indexed default branches and often returns nothing for small or new repositories.
An empty result never proves absence. Fall back to listing and reading.

## Method
1. **Map the whole repository first.** List the root, then walk the source tree breadth-first until you know every
   source package/module and what it is for. Listings are cheap; do not skip packages because their names look unrelated.
2. **Find the runtime and deployment configuration**: application config files, and deployment manifests
   (Kubernetes YAML, Helm charts/values, Dockerfiles, compose files). Manifests are where temporary mitigations are
   applied (resource limits/requests, replicas, env vars) and where the platform's behaviour is defined
   (probes and their periods, schedules), which often explains timing signals.
3. **Use the signals to choose files.** Match exact log text, cadence, thread names and counts to code that could
   produce them. Consider every entry point: request handlers, scheduled/background jobs, platform-invoked hooks
   such as health checks, and startup code.
4. **Read candidates fully.** When you find the defect pattern, check the other files you explored for the same pattern.
5. Budget: at most 20 file/directory reads for exploration. Do not re-read a file, except the mandatory re-read from
   the fix branch right before committing.
6. After reading, record NOTES: `file → relevant lines → verdict (explains signal X / same defect / clean)`.
