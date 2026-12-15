package com.causa.app.orchestrator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Shared state of one run: the fields each step produces for the next. Backed by a JSON object so worker
 * output merges in as it is. Not thread-safe; a run is executed by one thread.
 */
public final class HandoffBag {

    public static final String CORRELATION_ID = "correlationId";
    public static final String TARGET_WORKLOAD = "target_workload";
    public static final String ALERT_FINGERPRINT = "alert_fingerprint";
    public static final String DIAGNOSIS_JSON = "diagnosis_json";
    public static final String PERFORMANCE_DIAGNOSIS_JSON = "performance_diagnosis_json";
    public static final String OPTIMIZATIONS_FOUND = "optimizations_found";
    public static final String ISSUE_URL = "issue_url";
    public static final String CHANGE_KIND = "changeKind";
    public static final String PR_URL = "pr_url";
    public static final String REPOSITORY_URL = "repository_url";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ObjectNode data;

    private HandoffBag(ObjectNode data) {
        this.data = data;
    }

    /** A bag seeded from the caller's input (a non-object input gives an empty bag). */
    public static HandoffBag seed(JsonNode input) {
        return new HandoffBag(input != null && input.isObject() ? ((ObjectNode) input).deepCopy() : JSON.createObjectNode());
    }

    /** True when the key is present with a real value (not null, not an empty string). */
    public boolean has(String key) {
        JsonNode v = data.get(key);
        return v != null && !v.isNull() && !(v.isTextual() && v.asText().isBlank());
    }

    /** True when the key is the boolean true (or the text "true"). */
    public boolean isTrue(String key) {
        JsonNode v = data.get(key);
        return v != null && (v.isBoolean() ? v.asBoolean() : v.isTextual() && "true".equalsIgnoreCase(v.asText()));
    }

    public String text(String key) {
        JsonNode v = data.get(key);
        return v == null || v.isNull() ? null : v.isValueNode() ? v.asText() : v.toString();
    }

    public JsonNode get(String key) {
        return data.get(key);
    }

    public void put(String key, String value) {
        data.put(key, value);
    }

    public void set(String key, JsonNode value) {
        if (value != null) {
            data.set(key, value.deepCopy());
        }
    }

    /** Merges a worker's output fields into the bag; an existing key is overwritten. Non-object output is ignored. */
    public void merge(JsonNode output) {
        if (output != null && output.isObject()) {
            data.setAll((ObjectNode) output.deepCopy());
        }
    }

    /** Merges step parameters (e.g. changeKind) into the bag. */
    public void merge(Map<String, String> parameters) {
        parameters.forEach(data::put);
    }

    /** The first of the keys that is missing, in order; empty when all are present. */
    public List<String> missing(List<String> keys) {
        List<String> missing = new ArrayList<>();
        for (String k : keys) {
            if (!has(k)) {
                missing.add(k);
            }
        }
        return missing;
    }

    public List<String> keys() {
        List<String> keys = new ArrayList<>();
        Iterator<String> it = data.fieldNames();
        it.forEachRemaining(keys::add);
        return keys;
    }

    /** A copy of the whole bag, used as a worker's input. */
    public ObjectNode snapshot() {
        return data.deepCopy();
    }
}
