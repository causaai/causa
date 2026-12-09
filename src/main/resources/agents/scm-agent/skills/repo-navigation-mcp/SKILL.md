---
name: repo-navigation-mcp
description: Explore a repository through GitHub MCP without a shell, building inventories of deployment variants, switches and sizing.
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
2. **Find every deployment variant and runtime config**: application config files, Kubernetes manifests (all of them,
   in every directory), overlays, Helm charts/values, Dockerfiles, compose files, and run/start scripts. Several files
   may deploy the same workload with different settings (e.g. a baseline and a test scenario). Read each one that could
   deploy the affected workload.
3. **Build the inventories** (NOTES):
   - deployment variants: `file → namespace / workload → matches the affected workload? (why)`
   - switches and sizing: `setting → value in each variant` (fault-injection/feature switches, heap flags, memory
     limits/requests, thread/connection pool sizes, probe periods and thresholds, replicas)
4. **Use the signals to choose source files.** Match exact log text, cadence, thread names and counts to code that
   could produce them. Consider every entry point: request handlers, scheduled/background jobs, platform-invoked
   hooks such as health checks, and startup code. For each switch, read the code it controls.
5. **Read candidates fully.** When you find a defect pattern, check every other source file that uses the same API.
6. Budget: at most 25 file/directory reads for P3–P5. Do not re-read a file, except the re-read from the fix branch
   before committing and the P8 review.
