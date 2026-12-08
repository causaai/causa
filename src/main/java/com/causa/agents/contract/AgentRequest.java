package com.causa.agents.contract;

import java.util.Map;

public record AgentRequest(
    String runId,
    String agentName,
    String operation,
    Map<String, Object> inputPayload,
    Map<String, Object> contextData,
    Map<String, String> metadata
) {}
