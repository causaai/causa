#!/bin/bash
# Manual check of the agent runtime with no real LLM or MCP server.
# Starts a stub LLM (:9099), a stub MCP server (:9098) and the app (:8082) for one agent folder under agents/,
# calls POST /agent/invoke, prints what happened, then stops only the processes it started.
#   scripts/manual-test/run-check.sh            # agents/_template
#   AGENT=other scripts/manual-test/run-check.sh
set -u
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../.." && pwd)
AGENT=${AGENT:-_template}
export CHECK_DIR=$(mktemp -d)

python3 "$HERE/fake_llm.py" >/dev/null 2>&1 & STUB=$!
python3 "$HERE/fake_mcp.py" >/dev/null 2>&1 & MCP=$!
cd "$ROOT"
AGENT_NAME=$AGENT MCP_KUBERNETES_TOKEN=dummy-token \
LLM_PROVIDER=openai LLM_MODEL_NAME=stub LLM_BASE_URL=http://127.0.0.1:9099/v1 LLM_API_KEY=dummy \
  ./mvnw -q quarkus:dev -Ddebug=false -Dquarkus.http.port=8082 -Dquarkus.console.enabled=false \
  -Dquarkus.analytics.disabled=true -Dquarkus.devservices.enabled=false \
  -Dcausa.agent.mcp.kubernetes.url=http://127.0.0.1:9098/mcp >"$CHECK_DIR/app.log" 2>&1 & APP=$!
cleanup(){ pkill -P $APP 2>/dev/null; kill $APP $STUB $MCP 2>/dev/null; sleep 3; rm -rf "$CHECK_DIR"; }
trap cleanup EXIT

for i in $(seq 1 90); do grep -q -E "Listening on|Failed to start" "$CHECK_DIR/app.log" && break; sleep 1; done
grep -E "AgentRuntime|Listening on|Failed to start|\[error\]" "$CHECK_DIR/app.log" | sed -E 's/^[0-9-]+ [0-9:,]+ //' | cut -c1-200 | head -4

echo "--- invoke ($AGENT):"
curl -s -m 60 -X POST localhost:8082/agent/invoke -H 'Content-Type: application/json' \
  -d "{\"id\":\"run-1\",\"agentName\":\"$AGENT\",\"input\":{\"namespace\":\"shop\",\"workload\":\"cart\"}}"; echo

echo "--- what the LLM received:"
python3 - <<PY
import json
d = json.load(open("$CHECK_DIR/last_request.json"))
for m in d["messages"]:
    print("  ", m["role"], "|", str(m.get("content"))[:110].replace("\n", " / "))
print("   tools:", [t["function"]["name"] for t in d.get("tools", [])])
PY

echo "--- what the MCP server saw:"
python3 - <<PY
import json
for l in open("$CHECK_DIR/mcp_calls.log"):
    d = json.loads(l)
    print("  ", d["method"], "| auth:", d["auth"], "|", (d["params"] or {}).get("name", ""))
PY
