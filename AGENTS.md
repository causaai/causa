# AGENTS.md

This file provides guidance to agents when working with code in this repository.

## Build & Test Commands
- **Build**: `mvn compile` (or `mvn clean package`)
- **Dev Mode**: `mvn quarkus:dev`
- **Run All Tests**: `mvn test`
- **Run Single Test Class**: `mvn test -Dtest=RulesetTest`
- **Run Single Test Method**: `mvn test -Dtest=RulesetTest#parsesAValidRuleset`

## Architecture & Project Specifics
- **Stack**: Java 21, Quarkus 3.39 (Arc CDI, RESTEasy Reactive), LangChain4j, NetworkNT JSON Schema.
- **Agent Declarations**: Agents reside in `src/main/resources/agents/<id>/` (`agent.yaml`, `prompts/`, `schemas/`, `skills/`, `rulesets/`, `evals/`). Folders starting with `_` (e.g. `_template/`) are ignored by `DirectorySpecSource`.
- **Tool Naming Bridge**: MCP tools are configured with dot notation (`server.tool`) in `agent.yaml`, but exposed to LLMs as `server__tool` (`ToolSet.SEP = "__"`) because model APIs disallow dots.
- **Tool Policy**: Default-deny model. Tools require matching `mcp.allow_tools`; `mcp.deny_tools` always takes precedence over allow patterns.
- **Validation Engine**: Deterministic `RULE_BASED_PRIORITY` evaluation: exclusion rule match -> `CONTRADICTED`, required rule fail -> `UNSUPPORTED`, required rule absent from trace -> `INCONCLUSIVE`, weighted score -> `VERIFIED`/`PARTIAL`/`UNSUPPORTED`.
- **Correction Loop**: `AgentInstance.MAX_ATTEMPTS = 2`. When output fails schema or ruleset validation, error details are fed back to the model for a single retry attempt.

## Code Style & Conventions
- **Types**: Use Java 21 `record` for immutable data structures, DTOs, and internal state.
- **Logging**: Use JBoss Logging (`org.jboss.logging.Logger`) with formatted logging (`LOG.infof()`, `LOG.warnf()`, `LOG.errorf()`).
- **Exceptions**: Throw `SpecException` for configuration and spec loading failures. Use `AgentInputException` (HTTP 400), `AgentOutputException` (HTTP 422), or `McpUnavailableException` (HTTP 502) in request execution.
- **Placeholders**: `{{var}}` in prompt templates (validated against input schema properties); `${input.var}` in validation rulesets; `${VAR:-default}` in `mcp.json`.
- **Testing**: Test mocks replace LLM and MCP layers via `@Alternative` / `@Priority(1)` CDI beans (`TestChatModelFactory` with `ScriptedChatModel`, and `FakeMcpConnector`).
