package com.causa.agents.contract;

import java.util.List;
import java.util.Map;

public record AgentVerdict(
    boolean passed,
    double score,
    String status,
    Map<String, Object> ruleResults,
    Map<String, Object> assertionResults,
    List<String> reasons
) {}
