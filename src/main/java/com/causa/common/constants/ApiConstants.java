package com.causa.common.constants;

/**
 * API Constants
 *
 * <p>Contains API response keys and health-check constants.
 *
 * @since 1.0.0
 */
public final class ApiConstants {

    private ApiConstants() {
        // Prevent instantiation
    }

    /**
     * Common API response keys.
     */
    public static final class Response {
        private Response() {}

        public static final String STATUS_KEY = "status";
        public static final String MESSAGE_KEY = "message";
    }

    /**
     * Common API status values.
     */
    public static final class Status {
        private Status() {}

        public static final String UP = "UP";
        public static final String DOWN = "DOWN";
        public static final String READY = "READY";
        public static final String NOT_READY = "NOT_READY";
    }

    /**
     * Health check constants.
     */
    public static final class Health {
        private Health() {}

        public static final String LIVENESS_NAME = "causa-liveness";
        public static final String READINESS_NAME = "causa-readiness";

        public static final String LIVENESS_UP_MESSAGE = "Causa is alive and running";
        public static final String READINESS_UP_MESSAGE = "Causa is ready to accept requests";
        public static final String READINESS_DOWN_MESSAGE = "Causa is not ready to accept requests";
    }

    /**
     * API version constants.
     */
    public static final class Version {
        private Version() {}

        public static final String API_V1 = "/api/v1";
    }

    /**
     * API endpoint paths organized by resource.
     */
    public static final class Paths {
        private Paths() {}

        /**
         * Webhook endpoints for external system integrations.
         */
        public static final class Webhooks {
            private Webhooks() {}

            public static final String ALERTS = Version.API_V1 + "/webhooks/alerts";
        }

        /**
         * Alert query API.
         * GET /api/v1/alerts              — list alerts (optionally filtered by workload_name and/or namespace)
         * GET /api/v1/alerts/{id}         — single alert by ID
         */
        public static final class Alerts {
            private Alerts() {}

            public static final String BASE              = Version.API_V1 + "/alerts";
            public static final String PATH_PARAM_ID     = "id";
            public static final String BY_ID             = "/{" + PATH_PARAM_ID + "}";
            public static final String QUERY_WORKLOAD    = "workload_name";
            public static final String QUERY_NAMESPACE   = "namespace";
        }

        /**
         * Diagnostics query API.
         * GET /api/v1/diagnostics        — list all diagnostics (summary)
         * GET /api/v1/diagnostics/{id}   — full diagnostic detail
         */
        public static final class Diagnostics {
            private Diagnostics() {}

            public static final String BASE       = Version.API_V1 + "/diagnostics";
            public static final String PATH_PARAM = "id";
            public static final String BY_ID      = "/{" + PATH_PARAM + "}";
            public static final String QUERY_NAMESPACE = "namespace";
            public static final String QUERY_WORKLOAD  = "workload_name";
        }

        /**
         * Health check paths.
         */
        public static final class Health {
            private Health() {}

            public static final String LIVENESS = "/q/health/live";
            public static final String READINESS = "/q/health/ready";
            public static final String HEALTHZ = Version.API_V1 + "/healthz";
        }

        /**
         * Cluster inventory API.
         * GET  /api/v1/cluster/inventory            — aggregated inventory (?namespace, ?workloadType, ?refresh)
         * GET  /api/v1/cluster/namespaces           — namespaces
         * GET  /api/v1/cluster/workloads            — workloads (?namespace, ?workloadType)
         * GET  /api/v1/cluster/datasources          — telemetry datasources
         * POST /api/v1/cluster/benchmark/reflect    — reflection latency benchmark
         */
        public static final class Cluster {
            private Cluster() {}

            public static final String BASE = Version.API_V1 + "/cluster";

            // Sub-resource segments (relative to BASE)
            public static final String INVENTORY_SEGMENT   = "/inventory";
            public static final String NAMESPACES_SEGMENT  = "/namespaces";
            public static final String WORKLOADS_SEGMENT   = "/workloads";
            public static final String DATASOURCES_SEGMENT = "/datasources";
            public static final String BENCHMARK_REFLECT_SEGMENT = "/benchmark/reflect";

            // Query parameters
            public static final String QUERY_NAMESPACE     = "namespace";
            public static final String QUERY_WORKLOAD_TYPE = "workloadType";
            public static final String QUERY_REFRESH       = "refresh";
            public static final String QUERY_RESOURCE_TYPE = "resourceType";
        }

        /**
         * Configuration management API.
         *
         * <p>Generic key-value configs:
         * GET  /api/v1/configs              — list all configs (optional ?category filter)
         * GET  /api/v1/configs/{key}        — single config by key
         * POST /api/v1/configs              — upsert config values
         *
         * <p>Observability platform configs:
         * GET    /api/v1/configs/observability                      — list all observability configs
         * PUT    /api/v1/configs/observability/{platform}           — upsert observability config
         * DELETE /api/v1/configs/observability/{platform}/{name}    — delete observability config
         *
         * <p>LLM provider configs:
         * GET    /api/v1/configs/llm                                — list all LLM provider configs
         * PUT    /api/v1/configs/llm/{provider}                     — upsert LLM provider config
         * DELETE /api/v1/configs/llm/{provider}                     — delete LLM provider config
         *
         * <p>Integration platform configs:
         * GET    /api/v1/configs/integrations                       — list all integration configs
         * PUT    /api/v1/configs/integrations/{platform}            — upsert integration config
         * DELETE /api/v1/configs/integrations/{platform}/{name}     — delete integration config
         */
        public static final class Configs {
            private Configs() {}

            public static final String BASE = Version.API_V1 + "/configs";

            // Path param and query param for generic sub-resource
            public static final String PATH_PARAM_KEY = "key";
            public static final String QUERY_CATEGORY = "category";

            // Sub-resource segments
            public static final String OBSERVABILITY_SEGMENT = "/observability";
            public static final String LLM_SEGMENT           = "/llm";
            public static final String INTEGRATIONS_SEGMENT  = "/integrations";
            public static final String GENERIC_SEGMENT        = "/generic";
            public static final String GENERIC_BY_KEY         = GENERIC_SEGMENT + "/{" + PATH_PARAM_KEY + "}";

            // Path params for sub-resources
            public static final String PATH_PARAM_PLATFORM = "platform";
            public static final String PATH_PARAM_PROVIDER = "provider";

            public static final String BY_PLATFORM          = "/{" + PATH_PARAM_PLATFORM + "}";
            public static final String BY_PROVIDER          = "/{" + PATH_PARAM_PROVIDER + "}";
            public static final String BY_PLATFORM_AND_NAME = "/{" + PATH_PARAM_PLATFORM + "}/{name}";
        }

        /**
         * Pagination query parameter names shared across paginated list endpoints.
         *
         * <p>Default values and the max page size cap are configured in
         * {@code application.yml} under {@code causa.api.pagination.*} and injected
         * via {@code @ConfigProperty} in the service layer.
         */
        public static final class Pagination {
            private Pagination() {}

            public static final String QUERY_PAGE      = "page";
            public static final String QUERY_PAGE_SIZE = "page_size";

            /** Default number of items returned per page when {@code page_size} is omitted. */
            public static final String DEFAULT_PAGE_SIZE = "20";

            /** Hard upper cap on page_size — requests above this are rejected with HTTP 400. */
            public static final int MAX_PAGE_SIZE = 100;
        }

    }

    /**
     * Health check response field keys.
     */
    public static final class HealthCheckResponse {
        private HealthCheckResponse() {}

        public static final String TIMESTAMP_KEY = "timestamp";
        public static final String VERSION_KEY = "version";
        public static final String COMPONENTS_KEY = "components";
        public static final String LATENCY_MS_KEY = "latency_ms";
    }

    /**
     * Structured logging field names.
     */
    public static final class LogFields {
        private LogFields() {}

        public static final String COMPONENT = "component";
        public static final String STATUS = "status";
        public static final String LATENCY_MS = "latency_ms";
        public static final String ERROR = "error";
        public static final String ENDPOINT = "endpoint";
        public static final String HTTP_STATUS = "http_status";
    }

}
