package com.causa.app.common.constants;

/**
 * API paths and query parameter constants for diagnostics and pagination.
 */
public final class ApiConstants {

    private ApiConstants() {
        throw new AssertionError("Utility class cannot be instantiated");
    }

    /**
     * API endpoint paths organized by resource.
     */
    public static final class Paths {

        private Paths() {
            throw new AssertionError("Utility class cannot be instantiated");
        }

        /**
         * Diagnostics query API paths and query parameters.
         */
        public static final class Diagnostics {

            private Diagnostics() {
                throw new AssertionError("Utility class cannot be instantiated");
            }

            public static final String BASE = "/api/v1/diagnostics";
            public static final String PATH_PARAM = "id";
            public static final String BY_ID = "/{" + PATH_PARAM + "}";
            public static final String QUERY_WORKLOAD = "workload_name";
            public static final String QUERY_NAMESPACE = "namespace";
        }

        /**
         * Pagination query parameter names and limits shared across paginated list endpoints.
         */
        public static final class Pagination {

            private Pagination() {
                throw new AssertionError("Utility class cannot be instantiated");
            }

            public static final String QUERY_PAGE = "page";
            public static final String QUERY_PAGE_SIZE = "page_size";

            /** Default number of items returned per page when {@code page_size} is omitted. */
            public static final String DEFAULT_PAGE_SIZE = "20";

            /** Hard upper cap on page_size — requests above this are rejected with HTTP 400. */
            public static final int MAX_PAGE_SIZE = 100;
        }
    }
}
