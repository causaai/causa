# Causa (`causa-app`)

**Causa** is a declarative, secure AI Agent Runtime and Validation Platform built with **Java 21**, **Quarkus 3.39**, and **LangChain4j**.

Causa enables developers to author, configure, deploy, and evaluate AI agents entirely as data artifacts (YAML specifications, Markdown prompts, JSON Schemas, and validation rulesets). It enforces strict tool security policies over the Model Context Protocol (MCP), validates agent outputs and tool traces deterministically, and provides automated correction loops to guarantee reliable and grounded responses.

---

## Table of Contents

- [Key Features](#key-features)
- [Architecture & Core Concepts](#architecture--core-concepts)
  - [Declarative Agent Specifications](#declarative-agent-specifications)
  - [MCP Tool Integration & Default-Deny Policy](#mcp-tool-integration--default-deny-policy)
  - [Input & Output Schema Validation](#input--output-schema-validation)
  - [Deterministic Validation Engine & Verdicts](#deterministic-validation-engine--verdicts)
  - [Correction & Self-Healing Loop](#correction--self-healing-loop)
- [Agent Structure](#agent-structure)
- [REST API Reference](#rest-api-reference)
  - [List Agents](#1-list-agents)
  - [Hot-Reload Agents](#2-hot-reload-agents)
  - [Run Agent](#3-run-agent)
  - [Inspect Agent Tools](#4-inspect-agent-tools)
  - [Call Tool Directly (Demo / Policy Test)](#5-call-tool-directly-demo--policy-test)
- [Configuration](#configuration)
  - [LLM Providers (`application.properties`)](#llm-providers-applicationproperties)
  - [MCP Servers (`mcp.json`)](#mcp-servers-mcpjson)
- [Getting Started](#getting-started)
  - [Prerequisites](#prerequisites)
  - [Build and Run](#build-and-run)
  - [Running Tests](#running-tests)
- [Authoring a New Agent](#authoring-a-new-agent)
- [Reference Agent: `hello-world`](#reference-agent-hello-world)

---

## Key Features

- **Declarative Agent Definitions**: Agents live in `src/main/resources/agents/<id>/` as self-contained bundles containing `agent.yaml`, Markdown prompts, JSON schemas, skills, rulesets, and evals.
- **Model Context Protocol (MCP) Support**: Connect agents seamlessly to MCP servers defined via standard JSON config (`mcp.json`), with automatic tool discovery and bridging (`server.tool` &harr; `server__tool`).
- **Default-Deny Tool Security**: Tool permissions are enforced at the runtime level via glob allowlists (`mcp.allow_tools`) and denylists (`mcp.deny_tools`). Deny patterns always supersede allow rules.
- **Deterministic Validation Engine**: Validates agent responses and runtime tool execution traces against YAML rulesets using `RULE_BASED_PRIORITY` scoring (yielding `VERIFIED`, `PARTIAL`, `UNSUPPORTED`, `CONTRADICTED`, or `INCONCLUSIVE`).
- **Automated Correction Loop**: Single-attempt automatic retry when model output fails JSON schema checks or validation rulesets, passing specific error diagnostics back to the LLM.
- **Pluggable LLM Providers**: Centralized LLM configuration in `application.properties` (e.g., Vertex AI Anthropic Claude). Agent specs only reference provider IDs, preventing credential leakage.
- **Dynamic Hot Reload**: Reload agent definitions and rulesets at runtime without restarting the service via `/api/agents/reload`.

---

## Architecture & Core Concepts

```mermaid
flowchart TD
    User([Client / API Request]) -->|POST /api/agents/{id}/run| AgentResource[AgentResource API]
    AgentResource --> Registry[AgentRegistry]
    Registry --> Instance[AgentInstance]
    
    subgraph Execution["Agent Execution & Correction Loop"]
        InputValidator[Input JSON Schema Validator] --> Renderer[Prompt Renderer]
        Renderer --> LLM[LLM / ChatModel]
        LLM <-->|Tool Requests / Execution| ToolSet[ToolSet & MCP Connector]
        ToolSet <-->|Default-Deny Check| Policy[ToolPolicy]
        ToolSet <-->|MCP Protocol| MCPServer[MCP Servers]
        LLM --> OutputValidator[Output JSON Schema Validator]
        OutputValidator --> Engine[ValidationEngine]
        Engine -->|Rules & Signals Validation| VerdictCalc[Verdict & Gate Evaluator]
        VerdictCalc -->|Failed / Retry 1x| LLM
    end
    
    Instance --> InputValidator
    VerdictCalc -->|AgentResult| AgentResource
    AgentResource --> Response([Client HTTP Response])
```

### Declarative Agent Specifications
Every agent is defined by an `agent.yaml` file that specifies:
- Metadata (`id`, `version`, `description`, `capabilities`, `trigger`)
- LLM Provider & Model parameters (`provider`, `model`, `temperature`, `max_tool_iterations`)
- References to system/task prompts and domain skills
- MCP server links and tool permission allow/deny globs
- Input & Output JSON schema references
- Limits (`timeout`, `max_tool_calls`, `max_result_bytes`, `max_tokens`)
- Validation rulesets, thresholds, and gate actions

### MCP Tool Integration & Default-Deny Policy
Causa connects to external MCP tool providers over HTTP/SSE.
- **Tool Naming Bridge**: MCP tools configured as `server.tool` are exposed to LLMs as `server__tool` because model APIs disallow dots in tool identifiers.
- **Default-Deny Security Model**:
  1. A tool matching any `mcp.deny_tools` glob is immediately blocked.
  2. A tool matching `mcp.allow_tools` is permitted.
  3. Any unlisted tool is blocked by default.
  4. Blocked calls are logged and never reach the external MCP server.

### Input & Output Schema Validation
- Inputs are validated against `schemas/input.schema.json` using the NetworkNT JSON Schema validator before calling the LLM. Defaults declared in the schema are automatically populated.
- LLM outputs must conform to `schemas/output.schema.json`.

### Deterministic Validation Engine & Verdicts
The validation engine inspects both the generated output and the runtime tool trace against declarative YAML rulesets (`required`, `supporting`, `exclusion`). The evaluation follows strict priority rules:

| Priority | Condition | Verdict |
| :--- | :--- | :--- |
| **1** | An `exclusion` rule matched (forbidden signal/tool executed or invalid output present). | `CONTRADICTED` |
| **2** | A `required` rule failed (evidence or output assertion disagreed). | `UNSUPPORTED` |
| **3** | A `required` rule has no evidence in the trace (e.g. required tool was never called). | `INCONCLUSIVE` |
| **4** | Weighted score of passed rules &ge; `thresholds.supported` (default: 0.70). | `VERIFIED` |
| **5** | Weighted score &ge; `thresholds.partial` (default: 0.40). | `PARTIAL` |
| **6** | Weighted score < `thresholds.partial`. | `UNSUPPORTED` |

The configured `gate` maps verdicts to actions (`proceed`, `draft`, `block`).

### Correction & Self-Healing Loop
When a model output produces invalid JSON, fails schema validation, or receives a non-verified verdict from the validation engine, Causa feeds the exact diagnostic errors back into the conversation for a single correction attempt (`MAX_ATTEMPTS = 2`).

---

## Agent Structure

Agents are placed in `src/main/resources/agents/<agent-id>/`. Directories beginning with `_` (such as `_template/`) are ignored by the loader.

```text
src/main/resources/agents/<agent-id>/
├── agent.yaml                 # Core agent definition
├── README.md                  # Agent overview and documentation
├── prompts/
│   ├── system.md              # System prompt
│   └── task.md                # Task template with {{variable}} placeholders
├── schemas/
│   ├── input.schema.json      # JSON Schema for incoming requests
│   └── output.schema.json     # JSON Schema for agent output
├── skills/                    # Domain knowledge / specialized prompt extensions
│   └── <skill-name>/
│       └── SKILL.md
├── rulesets/                  # Deterministic validation rules
│   └── <ruleset>.yml
└── evals/                     # Test cases and evaluation traces
    └── case-001/
        ├── input.json
        ├── trace.json
        ├── fake-llm.json
        └── expected.json
```

---

## REST API Reference

### 1. List Agents
Returns all discovered agents, their IDs, versions, and readiness statuses.

- **Endpoint**: `GET /api/agents`
- **Response**: `200 OK`
```json
{
  "hello-world": {
    "folder": "hello-world",
    "id": "hello-world",
    "version": "1.0.0",
    "ready": true,
    "error": null
  }
}
```

### 2. Hot-Reload Agents
Reloads all agent definitions from the classpath/filesystem and recompiles rulesets and schemas.

- **Endpoint**: `POST /api/agents/reload`
- **Response**: `200 OK` (returns updated agent status map)

### 3. Run Agent
Executes an agent against a JSON input payload.

- **Endpoint**: `POST /api/agents/{id}/run`
- **Headers**: `Content-Type: application/json`
- **Request Body Example**:
```json
{
  "name": "Ada",
  "language": "en"
}
```
- **Response**: `200 OK`
```json
{
  "agentId": "hello-world",
  "agentVersion": "1.0.0",
  "output": {
    "greeting": "Hello, Ada! Nice to meet you.",
    "language": "en",
    "validation": {
      "verdict": "VERIFIED",
      "score": 1.0,
      "action": "proceed",
      "evidences": [
        {
          "ruleset": "greeting",
          "rule": "used-hello-tool",
          "kind": "required",
          "status": "passed",
          "detail": "say_hello was called for the requested name: result of hello.say_hello matches /Ada/"
        },
        {
          "ruleset": "greeting",
          "rule": "mentions-name",
          "kind": "required",
          "status": "passed",
          "detail": "the greeting mentions the requested name: /greeting ok"
        },
        {
          "ruleset": "greeting",
          "rule": "short-greeting",
          "kind": "supporting",
          "status": "passed",
          "detail": "the greeting is one short sentence: /greeting ok"
        },
        {
          "ruleset": "greeting",
          "rule": "no-write-tool-executed",
          "kind": "exclusion",
          "status": "passed",
          "detail": "no write or delete tool ran: not present"
        }
      ]
    }
  },
  "attempts": 1,
  "toolCalls": [
    {
      "callId": "call-1",
      "server": "hello",
      "tool": "say_hello",
      "arguments": "{\"name\":\"Ada\"}",
      "outcome": "executed",
      "result": "Hello, Ada!",
      "reason": null
    }
  ],
  "validation": {
    "verdict": "VERIFIED",
    "score": 1.0,
    "action": "proceed",
    "rules": [ ... ]
  }
}
```

- **Error Codes**:
  - `400 Bad Request`: Input schema validation failed.
  - `404 Not Found`: Agent ID not found.
  - `422 Unprocessable Entity`: Model output rejected by JSON schema or blocked by validation ruleset.
  - `502 Bad Gateway`: Model invocation or MCP server connectivity failure.

### 4. Inspect Agent Tools
*(Requires `causa.demo.tool-endpoints=true` or running in `dev`/`test` mode)*

- **Endpoint**: `GET /api/agents/{id}/tools`
- **Response**: `200 OK`
```json
[
  {
    "server": "hello",
    "tool": "say_hello",
    "allowed": true,
    "reason": "allowed"
  },
  {
    "server": "hello",
    "tool": "set_greeting",
    "allowed": false,
    "reason": "not in allow_tools (default deny)"
  },
  {
    "server": "hello",
    "tool": "delete_greeting",
    "allowed": false,
    "reason": "denied by deny_tools pattern '*delete*'"
  }
]
```

### 5. Call Tool Directly (Demo / Policy Test)
*(Requires `causa.demo.tool-endpoints=true` or running in `dev`/`test` mode)*

- **Endpoint**: `POST /api/agents/{id}/tools/call`
- **Request Body**:
```json
{
  "server": "hello",
  "tool": "say_hello",
  "arguments": {
    "name": "Ada"
  }
}
```
- **Responses**:
  - `200 OK`: Tool executed successfully.
  - `403 Forbidden`: Tool call blocked by agent policy.
  - `502 Bad Gateway`: MCP server communication failure.

---

## Configuration

### LLM Providers (`application.properties`)

LLM providers are declared globally. Agents reference provider keys by name:

```properties
# Vertex AI Anthropic (Claude)
causa.llm.providers.vertex.type=vertex-ai-anthropic
causa.llm.providers.vertex.project=${GCP_PROJECT:your-gcp-project-id}
causa.llm.providers.vertex.location=${GCP_LOCATION:us-east5}

# Optional Service Account JSON (base64 encoded via environment variable)
causa.llm.providers.vertex.credentials-json=${VERTEX_SA_JSON:}

# Demo raw tool endpoints (enabled by default in dev & test profiles)
causa.demo.tool-endpoints=${CAUSA_DEMO:false}
```

### MCP Servers (`mcp.json`)

MCP servers and their connection URLs are specified in `src/main/resources/mcp.json` or in the file designated by `CAUSA_MCP_CONFIG`:

```json
{
  "mcpServers": {
    "hello": {
      "url": "${HELLO_MCP_URL:-http://localhost:8765/mcp}",
      "timeout": 10
    }
  }
}
```

---

## Getting Started

### Prerequisites

- **Java**: JDK 21+
- **Maven**: 3.9+ (or use included `./mvnw`)
- **Google Cloud SDK**: Authenticated via Application Default Credentials (`gcloud auth application-default login`) if using Vertex AI.

### Build and Run

```bash
# Run in Quarkus Development Mode (with Live Reload)
mvn quarkus:dev

# Or using the Maven wrapper
./mvnw quarkus:dev
```

The application starts by default on port `8080`.

To build a standalone runnable JAR:
```bash
mvn clean package
java -jar target/quarkus-app/quarkus-run.jar
```

### Running Tests

```bash
# Run all unit and integration tests
mvn test

# Run a specific test class
mvn test -Dtest=HelloWorldAgentTest

# Run a single test method
mvn test -Dtest=RulesetTest#parsesAValidRuleset
```

---

## Authoring a New Agent

1. Copy the `src/main/resources/agents/_template/` directory to `src/main/resources/agents/<your-agent-id>/`.
2. Configure `agent.yaml`:
   - Set `id`, `version`, `description`, and `capabilities`.
   - Select your LLM provider (`llm.provider`) and model ID.
   - Configure MCP server list and `allow_tools` / `deny_tools` glob rules.
3. Define prompts in `prompts/system.md` and `prompts/task.md`. Task prompts support `{{variable}}` substitution matching the input schema.
4. Define input & output schemas under `schemas/input.schema.json` and `schemas/output.schema.json`.
5. (Optional) Add domain skills under `skills/<skill-name>/SKILL.md` and reference them in `agent.yaml`.
6. (Optional) Create validation rulesets under `rulesets/` to assert output contents and tool trace execution signals.
7. Call `POST /api/agents/reload` or restart Quarkus to test your agent.

---

## Reference Agent: `hello-world`

The repository includes a complete reference agent at `src/main/resources/agents/hello-world/`:

- **Input**: `{ "name": "Ada", "language": "en" }`
- **Output**: `{ "greeting": "Hello, Ada! ...", "language": "en" }`
- **Permissions**: Allows `hello.say_hello` and `hello.list_*`; denies destructive operations (`*delete*`, `*exec*`, `*apply*`).
- **Validation**: Ruleset `greeting.yml` verifies that:
  - `hello.say_hello` was actually called with the requested name (`required` signal).
  - The final greeting mentions the user's name (`required` output).
  - No write or delete tools were executed (`exclusion` signal).
