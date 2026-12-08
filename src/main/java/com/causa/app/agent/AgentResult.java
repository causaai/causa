package com.causa.app.agent;

import com.causa.app.mcp.ToolCallRecord;
import com.causa.app.validation.ValidationResult;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * Validated agent output, how many model calls it took, and every tool call attempted (including blocked ones).
 * {@code validation} is the ruleset verdict; it is absent when the agent defines no rulesets.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AgentResult(String agentId, String agentVersion, JsonNode output, int attempts,
                          List<ToolCallRecord> toolCalls, ValidationResult validation) {}
