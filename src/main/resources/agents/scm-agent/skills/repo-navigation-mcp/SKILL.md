---
name: repo-navigation-mcp
description: Explore a repository through GitHub MCP without a shell, staying within a small read budget.
---

# Navigating a repository through GitHub MCP

You have no `ls`, `grep` or `find`. Use these instead:

| Need | Tool |
|---|---|
| `ls dir` | `github__get_file_contents` with `path: "<dir>"` (use `""` for the root) and `ref`. Returns entries with `name`, `path`, `type` |
| `cat file` | `github__get_file_contents` with `path: "<file>"` and `ref` |
| `grep` | `github__search_code` with `query: "<term> repo:<owner>/<repo>"` (optionally `language:java`, `path:src/main`) |
| recent history of a file | `github__list_commits` with `path` |

## Strategy (cheap → expensive)
1. Root listing → identify the stack (pom.xml / build.gradle / package.json / go.mod) and the source root.
2. Read the build file only if the stack or key libraries (e.g. JDBC, Hibernate, Agroal) matter for the fix.
3. Walk down the source tree one directory at a time, choosing directories by name from the issue's signals
   (`repository`, `dao`, `service`, `scheduler`, `rest`, …). Do not list unrelated trees (tests, docs, manifests)
   unless the issue points there.
4. Try `github__search_code` for distinctive terms (`executeQuery`, `prepareStatement`, `createStatement`, `getConnection`,
   a class name). **Caveat:** code search covers only indexed default branches and often returns nothing for small or
   new repositories. If it returns nothing, fall back to the directory walk. Never conclude "not present" from an empty search.
5. Read candidate files. Budget: at most 8 file reads for exploration. Choose by name and listing first.
6. After reading, write NOTES: file → relevant methods/lines → verdict (culprit / clean / irrelevant).

## Keeping context small
- Listings are cheap; whole files are not. Never read a file "just in case".
- Do not re-read a file you already read, except the mandatory re-read from the fix branch right before committing.
- Record facts in NOTES so you do not need to look back through raw tool output.
