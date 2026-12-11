package com.causa.app;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Replays the recorded cases under agents/diagnosis-agent/evals through the real agent: the scripted model asks
 * for the tools in the case's trace, the fake MCP server returns the recorded results, and the engine validates.
 */
@QuarkusTest
class DiagnosisAgentTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String EVALS = "agents/diagnosis-agent/evals/";

    @BeforeEach
    void reset() {
        FakeMcpConnector.received.clear();
        FakeMcpConnector.canned.clear();
        FakeMcpConnector.down = false;
    }

    @AfterEach
    void cleanUp() {
        FakeMcpConnector.canned.clear();
        FakeMcpConnector.downServers.clear();
    }

    private static JsonNode load(String caseDir, String file) throws IOException {
        try (InputStream in = DiagnosisAgentTest.class.getClassLoader().getResourceAsStream(EVALS + caseDir + "/" + file)) {
            assertTrue(in != null, "missing eval file " + caseDir + "/" + file);
            return JSON.readTree(in);
        }
    }

    /** Script: one model turn per recorded call (the tool name is model-facing: server__tool), then the final answer. */
    private static ScriptedChatModel script(String caseDir) throws IOException {
        JsonNode trace = load(caseDir, "trace.json");
        List<AiMessage> turns = new ArrayList<>();
        for (JsonNode c : trace.get("calls")) {
            FakeMcpConnector.canned.put(c.get("server").asText() + "." + c.get("tool").asText(), c.get("result").asText());
            turns.add(ScriptedChatModel.toolCall(c.get("id").asText(),
                    c.get("server").asText() + "__" + c.get("tool").asText(), c.get("args").toString()));
        }
        turns.add(AiMessage.from(load(caseDir, "fake-llm.json").get("turns").get(1).get("final").toString()));
        return new ScriptedChatModel(turns);
    }

    @Test
    void agentIsReadyAtStartup() {
        given().when().get("/api/agents").then().statusCode(200)
                .body("'diagnosis-agent'.ready", equalTo(true))
                .body("'diagnosis-agent'.version", equalTo("1.0.0"));
    }

    @Test
    void gcPressureCaseWithAllEvidenceIsVerified() throws IOException {
        String dir = "case-001-gc-pressure";
        ScriptedChatModel model = script(dir);
        TestChatModelFactory.model = model;

        given().contentType(ContentType.JSON).body(load(dir, "input.json").toString())
                .when().post("/api/agents/diagnosis-agent/run")
                .then().statusCode(200)
                .body("agentId", equalTo("diagnosis-agent"))
                .body("output.anomaly_type", equalTo("POSSIBLE_GC_PAUSE"))
                .body("output.recommendations.size()", equalTo(3))
                .body("output.validation.verdict", equalTo(load(dir, "expected.json").get("verdict").asText()))
                .body("output.validation.action", equalTo("proceed"))
                // the alert identity is echoed from the request by code, in Causa's field names
                .body("status", equalTo("COMPLETED"))
                .body("alert_id", equalTo("alrt_7f3a9c21b4d8e602"))
                .body("alert_name", equalTo("ContainerHighMemory"))
                .body("severity", equalTo("critical"))
                .body("alert_received_at", equalTo("2026-12-09T09:58:41Z"))
                .body("workload_info.pod_name", equalTo("quarkus-perf-app-6d9f7b8c5-x2k4q"))
                .body("workload_info.workload_name", equalTo("quarkus-perf-app"))
                .body("workload_info.namespace", equalTo("quarkus-bench"))
                .body("workload_info.cluster_name", equalTo("chaos-lab"))
                .body("workload_info.workload_type", equalTo("Deployment"))
                // confidence is served as two fields, as in Causa's diagnostic response
                .body("output.rca_confidence_score", equalTo(0.78f))
                .body("output.confidence_summary", containsString("No OOMKilled event"))
                .body("output.validation.evidences.find { it.rule == 'used-pod-status' }.status", equalTo("passed"))
                .body("output.validation.evidences.find { it.rule == 'used-jafra' }.status", equalTo("passed"))
                .body("attempts", equalTo(1));

        var messages = model.requests.get(0);
        String system = ((SystemMessage) messages.get(0)).text();
        String user = ((UserMessage) messages.get(1)).singleText();
        assertTrue(system.contains("Root Cause Analysis"), "RCA role is in the system prompt");
        assertTrue(system.contains("# Skill: kubernetes-diagnostics"), "skill text is appended");
        assertTrue(system.contains("# Skill: async-profiler-diagnostics"), "skill text is appended");
        assertFalse(system.contains("name: kubernetes-diagnostics"), "frontmatter must be stripped");
        assertTrue(user.contains("Pod: quarkus-perf-app-6d9f7b8c5-x2k4q"), user);
        assertTrue(user.contains("Fired at: 2026-12-09T09:58:41Z"), user);
        assertTrue(model.toolNamesOffered.get(0).contains("kubernetes__pods_get"), "allowed tool is offered");
        assertTrue(FakeMcpConnector.received.stream().anyMatch(s -> s.startsWith("async-profiler.get_flame_graph")));
    }

    @Test
    void oomKilledCaseWithOnlyPodEvidenceIsPartial() throws IOException {
        String dir = "case-002-oom-killed";
        TestChatModelFactory.model = script(dir);

        given().contentType(ContentType.JSON).body(load(dir, "input.json").toString())
                .when().post("/api/agents/diagnosis-agent/run")
                .then().statusCode(200)
                .body("output.anomaly_type", equalTo("OOM_KILLED"))
                .body("output.validation.verdict", equalTo("PARTIAL"))
                .body("output.validation.action", equalTo("draft"))
                .body("output.validation.evidences.find { it.rule == 'used-prometheus-memory' }.status", equalTo("no_evidence"));
    }

    @Test
    void noEvidenceAtAllIsInconclusiveNotInvented() throws IOException {
        String dir = "case-002-oom-killed";
        String answer = load(dir, "fake-llm.json").get("turns").get(1).get("final").toString();
        TestChatModelFactory.model = new ScriptedChatModel(answer);

        given().contentType(ContentType.JSON).body(load(dir, "input.json").toString())
                .when().post("/api/agents/diagnosis-agent/run")
                .then().statusCode(200)
                .body("output.validation.verdict", equalTo("INCONCLUSIVE"))
                .body("output.validation.evidences.find { it.rule == 'used-pod-status' }.status", equalTo("no_evidence"));
    }

    @Test
    void alertFieldsTheRequestLeftUnsetAreOmittedNotDefaulted() throws IOException {
        String dir = "case-002-oom-killed";
        TestChatModelFactory.model = script(dir);
        // only the required fields: alert_id, severity, alert_timestamp, cluster, workload_* fall back to "(none)" / "(unknown)"
        String minimal = "{\"alert_name\":\"ContainerOOMKilled\",\"namespace\":\"payments\",\"pod_name\":\"payments-api-7d9f\","
                + "\"container_name\":\"payments-api\"}";

        given().contentType(ContentType.JSON).body(minimal)
                .when().post("/api/agents/diagnosis-agent/run")
                .then().statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("alert_name", equalTo("ContainerOOMKilled"))
                .body("workload_info.pod_name", equalTo("payments-api-7d9f"))
                .body("workload_info.namespace", equalTo("payments"))
                .body("$", not(hasKey("alert_id")))
                .body("$", not(hasKey("alert_received_at")))
                .body("workload_info", not(hasKey("cluster_name")))
                .body("workload_info", not(hasKey("workload_type")));
    }

    @Test
    void unreachablePrometheusAndJafraStillGiveADiagnosisFromKubernetes() throws IOException {
        String dir = "case-002-oom-killed";
        ScriptedChatModel model = script(dir);
        TestChatModelFactory.model = model;
        FakeMcpConnector.downServers.addAll(List.of("prometheus", "async-profiler"));

        given().contentType(ContentType.JSON).body(load(dir, "input.json").toString())
                .when().post("/api/agents/diagnosis-agent/run")
                .then().statusCode(200)
                .body("output.validation.verdict", equalTo("PARTIAL"))
                .body("toolCalls.findAll { it.outcome == 'error' }.server", hasItems("prometheus", "async-profiler"))
                .body("toolCalls.find { it.server == 'kubernetes' && it.tool == 'pods_get' }.outcome", equalTo("executed"));

        String user = ((UserMessage) model.requests.get(0).get(1)).singleText();
        assertTrue(user.contains("unreachable") && user.contains("prometheus") && user.contains("async-profiler"), user);
        assertTrue(model.toolNamesOffered.get(0).stream().noneMatch(n -> n.startsWith("prometheus__")), "no tools from a down server");
    }

    @Test
    void blockedWriteToolIsNotExecuted() throws IOException {
        String dir = "case-002-oom-killed";
        String answer = load(dir, "fake-llm.json").get("turns").get(1).get("final").toString();
        TestChatModelFactory.model = new ScriptedChatModel(List.of(
                ScriptedChatModel.toolCall("c1", "kubernetes__pods_delete", "{\"name\":\"x\"}"),
                AiMessage.from(answer)));

        given().contentType(ContentType.JSON).body(load(dir, "input.json").toString())
                .when().post("/api/agents/diagnosis-agent/run")
                .then().statusCode(200)
                .body("toolCalls.find { it.tool == 'pods_delete' }.outcome", equalTo("blocked"));
        assertTrue(FakeMcpConnector.received.isEmpty(), "blocked call must not reach the MCP server");
    }

    @Test
    void invalidInputIsRejectedBeforeCallingTheModel() {
        ScriptedChatModel model = new ScriptedChatModel("{}");
        TestChatModelFactory.model = model;
        given().contentType(ContentType.JSON).body("{\"alert_name\":\"X\"}")
                .when().post("/api/agents/diagnosis-agent/run")
                .then().statusCode(400)
                .body("details", hasItem(containsString("namespace")));
        assertTrue(model.requests.isEmpty());
    }
}
