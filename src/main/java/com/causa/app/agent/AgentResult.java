package com.causa.app.agent;

import com.causa.app.mcp.ToolCallRecord;
import com.causa.app.validation.ValidationResult;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * Validated agent output, how many model calls it took, and every tool call attempted (including blocked ones).
 * {@code validation} is the ruleset verdict; it is absent when the agent defines no rulesets.
 *
 * <p>When the request is an alert (it has an {@code alert_name}), the alert identity is echoed from the request,
 * copied by code and not by the model, so a result can always be matched to its alert: {@code status},
 * {@code alert_id}, {@code alert_name}, {@code severity}, {@code alert_received_at} and {@code workload_info}, named
 * as in Causa's diagnostic response. Values the request left unset are omitted.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"agentId", "agentVersion", "status", "alert_id", "alert_name", "severity", "alert_received_at",
        "workload_info", "output", "attempts", "toolCalls", "validation"})
public record AgentResult(String agentId, String agentVersion,
                          String status,
                          @JsonProperty("alert_id") String alertId,
                          @JsonProperty("alert_name") String alertName,
                          String severity,
                          @JsonProperty("alert_received_at") String alertReceivedAt,
                          @JsonProperty("workload_info") WorkloadInfo workloadInfo,
                          JsonNode output, int attempts,
                          List<ToolCallRecord> toolCalls, ValidationResult validation) {

    private static final String UNKNOWN = "(unknown)";
    private static final String NONE = "(none)";

    /** Same five fields as Causa's workload_info. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record WorkloadInfo(@JsonProperty("pod_name") String podName,
                               @JsonProperty("workload_name") String workloadName,
                               @JsonProperty("namespace") String namespace,
                               @JsonProperty("cluster_name") String clusterName,
                               @JsonProperty("workload_type") String workloadType) {}

    /** Builds the result, echoing the alert identity from {@code input} when the request is an alert. */
    public static AgentResult of(String agentId, String agentVersion, JsonNode input, JsonNode output, int attempts,
                                 List<ToolCallRecord> toolCalls, ValidationResult validation) {
        if (input == null || !input.hasNonNull("alert_name")) {
            return new AgentResult(agentId, agentVersion, null, null, null, null, null, null,
                    output, attempts, toolCalls, validation);
        }
        WorkloadInfo workload = new WorkloadInfo(text(input, "pod_name"), text(input, "workload_name"),
                text(input, "namespace"), text(input, "cluster"), text(input, "workload_type"));
        return new AgentResult(agentId, agentVersion, "COMPLETED", text(input, "alert_id"), text(input, "alert_name"),
                text(input, "severity"), text(input, "alert_timestamp"), workload,
                output, attempts, toolCalls, validation);
    }

    /** The field's text, or null when it is absent or still holds the input schema's "not provided" default. */
    private static String text(JsonNode input, String field) {
        JsonNode n = input.get(field);
        if (n == null || n.isNull()) {
            return null;
        }
        String s = n.asText();
        return s.isBlank() || UNKNOWN.equals(s) || NONE.equals(s) ? null : s;
    }
}
