package com.causa.agent.common.constants;

/**
 * Common constants used across the Causa agent runtime, registry, and API layers.
 */
public final class AgentConstants {

    private AgentConstants() {
        // Prevent instantiation of utility class
    }

    // Default configuration and fallback values
    public static final String DEFAULT_AGENT_NAME = "diagnosis";
    public static final String DEFAULT_OPERATION = "run";
    public static final String DEFAULT_API_VERSION = "causa/v1";
    public static final String DEFAULT_KIND = "Agent";
    public static final String DEFAULT_LLM_REF = "platform-default";
    public static final String DEFAULT_VALIDATION_AGGREGATE = "WEIGHTED_AVERAGE";
    public static final String DEFAULT_AGENTS_DIR_ENV = "AGENTS_DIR";

    // Common error messages
    public static final String ERR_AGENT_DEFINITION_NULL = "Agent definition must not be null";
    public static final String ERR_AGENT_NAME_BLANK = "Agent name must not be blank";
    public static final String ERR_AGENT_REQUEST_PAYLOAD_MISSING = "Missing agent request payload";
    public static final String ERR_AGENT_REGISTRY_NULL = "AgentRegistry must not be null";
    public static final String ERR_AGENT_FACTORY_NULL = "AgentFactory must not be null";
    public static final String ERR_YAML_CONTENT_NULL = "YAML content must not be null";
    public static final String ERR_INPUT_STREAM_NULL = "InputStream must not be null";
    public static final String ERR_FILE_PATH_NULL = "File path must not be null";
    public static final String ERR_EXECUTION_STATUS_NULL = "Execution status must be explicitly set on AgentResult";
}
