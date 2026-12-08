# Causa Multi-Agent System

Causa provides a multi-agent orchestration and diagnostic framework built on Quarkus and Java 21. It enables declarative agent definitions, isolated tool execution, structured message contracts, and automated dual-layer validation.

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
  * `agentName`: Target agent to execute (e.g., `diagnosis`, `remediation`)
  * `operation`: Specific task or operation mode (e.g., `run`, `validate`)
  * `input`: Input payload as an unmodifiable key-value map

* **`AgentResult`**: Immutable execution outcome containing:
  * `id`, `correlationId`, `agentName`, `operation`
  * `status`: `RUNNING`, `SUCCEEDED`, `FAILED`, `TIMED_OUT`
  * `output`: Structured result payload
  * `validationResult`: Dual-layer validation summary (`verdict`, `score`, `ruleVerdict`, `llmVerdict`, `details`)
  * `error`: Error message in case of failure
  * `startedAt`, `finishedAt`: Execution timestamps

### 2. Declarative Agent Spec (`com.causa.agent.registry`)

* **`Agent`**: Encapsulates agent metadata and specification:
  * `metadata`: Agent name and description
  * `spec`:
    * `prompts`: References to system and task prompt templates
    * `llm`: Model configuration (temperature, max tokens, provider)
    * `workflows`: Pre-execution data processing workflows
    * `tools` / `skills`: Allowed MCP tools and runtime skills
    * `validation`: Verification strategy and thresholds
    * `limits`: Timeout, recursion depth, and retry limits

### 3. Agent Runtime (`com.causa.agent`)

* **`RunnableAgent`**: Manages the step-by-step lifecycle of an agent execution:
  1. Unpacks input payload into execution context
  2. Dispatches pre-LLM workflows
  3. Executes LLM tool reasoning loop
  4. Runs rule-based and LLM-as-a-judge validation
  5. Packages and returns the final `AgentResult`

### 4. REST Invocation API (`com.causa.agent.api`)

* **`POST /agent/invoke`**: Entry point for invoking agents in containerized/distributed environments when running with `CAUSA_ROLE=agent`.

---

## Quickstart

### Build and Run Tests

```bash
# Run unit and integration tests
./mvnw clean test

# Run agent-specific tests
./mvnw test -Dtest=AgentInvokeResourceTest,RunnableAgentTest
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
docker build -t quay.io/shbirada/causa-backend:agent .
```

### 3. Run Container

```bash
docker run -d --name causa-agent \
  -p 8080:8080 \
  -e CAUSA_ROLE=agent \
  quay.io/shbirada/causa-backend:agent
```
