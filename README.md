# Causa Multi-Agent System

Causa provides a multi-agent orchestration and diagnostic framework built on Quarkus and Java 21. It enables declarative agent definitions, isolated tool execution, structured message contracts, in-memory profile registries, and automated dual-layer validation.

---

## Architecture Overview

```
                          ┌───────────────────────────┐
                          │   POST /agent/invoke      │
                          └─────────────┬─────────────┘
                                        │
                                        ▼
                          ┌───────────────────────────┐
                          │    AgentInvokeResource    │
                          └─────────────┬─────────────┘
                                        │
                                        ▼
                          ┌───────────────────────────┐
                          │       AgentFactory        │◄──── AgentRegistry
                          └─────────────┬─────────────┘      (AgentLoader)
                                        │
                                        ▼
                          ┌───────────────────────────┐
                          │       RunnableAgent       │
                          └─────────────┬─────────────┘
                                        │
              ┌─────────────────────────┼─────────────────────────┐
              ▼                         ▼                         ▼
   ┌────────────────────┐    ┌────────────────────┐    ┌────────────────────┐
   │ 1. Workflows Hook  │    │ 2. Tool Loop Hook  │    │ 3. Validation Hook │
   │ (Pre-LLM pipeline) │    │ (LLM & Tools)      │    │ (Rules + LLM-judge)│
   └────────────────────┘    └────────────────────┘    └────────────────────┘
                                        │
                                        ▼
                          ┌───────────────────────────┐
                          │        AgentResult        │
                          └───────────────────────────┘
```

---

## Core Components

### 1. Message Contracts (`com.causa.agent.contract`)

* **`AgentRequest`**: Immutable input contract containing:
  * `id`: Unique run identifier
  * `correlationId`: Distributed trace / incident correlation ID
  * `agentName`: Target agent to execute (e.g., `diagnosis`, `scm`, `perf`)
  * `operation`: Specific task or operation mode (e.g., `run`, `validate`)
  * `input`: Input payload as an unmodifiable key-value map

* **`AgentResult`**: Immutable execution outcome containing:
  * `id`, `correlationId`, `agentName`, `operation`
  * `status`: `RUNNING`, `SUCCEEDED`, `FAILED`, `TIMED_OUT`
  * `output`: Structured result payload
  * `validationResult`: Dual-layer validation summary (`verdict`, `score`, `ruleVerdict`, `llmVerdict`, `details`)
  * `error`: Error message in case of failure
  * `startedAt`, `finishedAt`: Execution timestamps

### 2. Registry & Loader (`com.causa.agent.registry`)

* **`Agent`**: Declarative data record encapsulating agent metadata and spec (prompts, LLM config, workflows, MCP servers, skills, validation, limits).
* **`AgentRegistry`**: In-memory CDI-managed thread-safe registry holding loaded `Agent` definitions (`register`, `get`, `has`, `list`, `size`, `clear`).
* **`AgentLoader`**: Discovers and parses declarative `profile.yaml` / `agent.yaml` definitions from paths, input streams, and directory hierarchies (supporting `$AGENTS_DIR` overlay).

### 3. Agent Factory & Runtime (`com.causa.agent`)

* **`AgentFactory`**: CDI service that assembles `RunnableAgent` instances from registered agent names or declarative definitions, providing scaffolding fallback defaults.
* **`RunnableAgent`**: Manages the step-by-step lifecycle of an agent execution:
  1. Unpacks input payload into execution context
  2. Dispatches pre-LLM workflows
  3. Executes LLM tool reasoning loop
  4. Runs rule-based and LLM-as-a-judge validation
  5. Packages and returns the final `AgentResult`

### 4. Constants & Common Utilities (`com.causa.agent.common.constants`)

* **`AgentConstants`**: Common error messages, default agent names, fallback configurations, and environment variable keys.

### 5. REST Invocation API (`com.causa.agent.api`)

* **`POST /agent/invoke`**: Entry point for invoking agents in containerized/distributed environments when running with `CAUSA_ROLE=agent`. Injects `AgentFactory` to execute the target agent dynamically.

---

## Quickstart

### Build and Run Tests

```bash
# Run all unit tests
./mvnw clean test

# Run agent module tests
./mvnw test -Dtest=AgentRegistryTest,AgentLoaderTest,AgentFactoryTest,AgentInvokeResourceTest,RunnableAgentTest
```

### Run Locally with Quarkus Dev Mode

```bash
./mvnw quarkus:dev
```

### Invoke the Agent Endpoint

```bash
curl -X POST http://127.0.0.1:8080/agent/invoke \
  -H "Content-Type: application/json" \
  -d '{
    "id": "run-001",
    "correlationId": "corr-100",
    "agentName": "diagnosis",
    "operation": "run",
    "input": {
      "alertName": "OOMKilled",
      "namespace": "production",
      "podName": "payment-service-6d8b9f-xyz"
    }
  }'
```

**Response (`200 OK`):**
```json
{
  "id": "run-001",
  "correlationId": "corr-100",
  "agentName": "diagnosis",
  "operation": "run",
  "status": "SUCCEEDED",
  "output": {
    "alertName": "OOMKilled",
    "namespace": "production",
    "podName": "payment-service-6d8b9f-xyz"
  },
  "validationResult": {
    "verdict": "VERIFIED",
    "score": 1.0,
    "ruleVerdict": "PASSED",
    "llmVerdict": "PASSED",
    "details": {}
  },
  "startedAt": "2026-12-08T14:53:38.320701Z",
  "finishedAt": "2026-12-08T14:53:38.320720Z"
}
```

---

## Container Build & Deployment

### 1. Package Application

```bash
./mvnw clean package -DskipTests
```

### 2. Build Container Image

```bash
docker build -t quay.io/causa/causa-backend:agent .
```

### 3. Run Container

```bash
docker run -d --name causa-agent \
  -p 8080:8080 \
  -e CAUSA_ROLE=agent \
  quay.io/causa/causa-backend:agent
```
