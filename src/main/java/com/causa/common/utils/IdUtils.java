package com.causa.common.utils;

import org.apache.commons.lang3.RandomStringUtils;

/**
 * Application-layer ID generation utilities.
 *
 * <p>All entity IDs follow the convention {@code {prefix}_{16-char-alphanumeric}}.
 * Most IDs are 21 characters (4-char prefix + _ + 16 random).
 * Settings and cluster inventory IDs use longer two-part prefixes and {@code VARCHAR(24)} PK columns:
 * {@code ext_cnf_}, {@code llm_cnf_}, {@code clu_nsp_}, {@code clu_wkl_} and {@code clu_dts_}
 * = 24 characters total.
 *
 * <p>Uses {@link RandomStringUtils#secure()} which is backed by {@link java.security.SecureRandom}
 * — cryptographically strong and thread-safe. Produces 16 characters from a 62-char alphabet
 * (0-9, a-z, A-Z), giving ~95 bits of entropy per ID (vs ~64 bits from a UUID hex substring).
 *
 * <p>ID prefixes per table:
 * <pre>
 *   alerts          → alrt_&lt;16&gt;
 *   diagnostics     → diag_&lt;16&gt;
 *   context_data    → ctxd_&lt;16&gt;
 *   feedback        → fdbk_&lt;16&gt;
 *   configurations  → cnfg_&lt;16&gt;
 *   integrations    → intg_&lt;16&gt;
 *   health_checks   → hchk_&lt;16&gt;
 *   external_configs → ext_cnf_&lt;16&gt;
 *   llm_configs      → llm_cnf_&lt;16&gt;
 *   cluster_namespaces  → clu_nsp_&lt;16&gt;
 *   cluster_workloads   → clu_wkl_&lt;16&gt;
 *   cluster_datasources → clu_dts_&lt;16&gt;
 * </pre>
 *
 * @since 0.0.1
 */
public final class IdUtils {

    private IdUtils() {
        throw new AssertionError("Utility class cannot be instantiated");
    }

    /**
     * Generates a unique alert ID: {@code alrt_<16-char-alphanumeric>}.
     * Total length = 21 chars.
     */
    public static String generateAlertId() {
        return "alrt_" + randomAlphanumeric16();
    }

    /**
     * Generates a unique diagnostic ID: {@code diag_<16-char-alphanumeric>}.
     * Total length = 21 chars.
     */
    public static String generateDiagnosticId() {
        return "diag_" + randomAlphanumeric16();
    }

    /**
     * Generates a unique configuration ID: {@code cnfg_<16-char-alphanumeric>}.
     * Total length = 21 chars.
     */
    public static String generateConfigurationId() {
        return "cnfg_" + randomAlphanumeric16();
    }

    /**
     * Generates a unique external-config ID: {@code ext_cnf_<16-char-alphanumeric>}.
     * Total length = 24 chars. Used for {@code external_configs} rows (observability + integrations).
     */
    public static String generateExternalConfigId() {
        return "ext_cnf_" + randomAlphanumeric16();
    }

    /**
     * Generates a unique LLM-config ID: {@code llm_cnf_<16-char-alphanumeric>}.
     * Total length = 24 chars. Used for {@code llm_configs} rows.
     */
    public static String generateLlmConfigId() {
        return "llm_cnf_" + randomAlphanumeric16();
    }

    /**
     * Generates a unique cluster namespace ID: {@code clu_nsp_<16-char-alphanumeric>}.
     * Total length = 24 chars. Used for {@code cluster_namespaces} rows.
     */
    public static String generateClusterNamespaceId() {
        return "clu_nsp_" + randomAlphanumeric16();
    }

    /**
     * Generates a unique cluster workload ID: {@code clu_wkl_<16-char-alphanumeric>}.
     * Total length = 24 chars. Used for {@code cluster_workloads} rows.
     */
    public static String generateClusterWorkloadId() {
        return "clu_wkl_" + randomAlphanumeric16();
    }

    /**
     * Generates a unique cluster datasource ID: {@code clu_dts_<16-char-alphanumeric>}.
     * Total length = 24 chars. Used for {@code cluster_datasources} rows.
     */
    public static String generateClusterDatasourceId() {
        return "clu_dts_" + randomAlphanumeric16();
    }

    /** Returns 16 alphanumeric characters from a SecureRandom source. */
    private static String randomAlphanumeric16() {
        return RandomStringUtils.secure().nextAlphanumeric(16);
    }
}
