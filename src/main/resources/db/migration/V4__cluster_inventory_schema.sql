
-- =============================================================================
-- Causa Backend - Cluster Inventory Schema
-- Flyway Migration: V3
-- PostgreSQL 14+
--
-- Cache of live Kubernetes / OpenShift cluster state.
--
-- Tables:
--   1. cluster_namespaces
--   2. cluster_workloads
--   3. cluster_pods
--
-- ID convention: {3-letter}_{3-letter}_{16-char-alphanumeric}
-- VARCHAR(24)
--
-- cluster_namespaces -> clu_nsp_<16>
-- cluster_workloads  -> clu_wkl_<16>
-- cluster_pods       -> clu_pod_<16>
--
-- IDs are generated and validated by the application layer (IdUtils).
--
-- Design notes:
--   * Natural unique keys support atomic INSERT ... ON CONFLICT upserts.
--   * Namespace is stored as a plain name to support out-of-order watch events.
--   * Pods are stored independently from workloads.
--   * Pods reference their owning workload through workload_id.
--   * workload_id is nullable to support standalone Pods.
--   * ON DELETE SET NULL preserves Pods if a workload is deleted.
--   * last_seen_at is refreshed on every upsert.
--   * Reconciliation purges rows whose last_seen_at is older than
--     the sync marker.
--   * Use clock_timestamp(), not CURRENT_TIMESTAMP, for timestamps.
--   * The reconciliation marker must be captured before listing the cluster.
-- =============================================================================


-- =============================================================================
-- 0. SHARED TRIGGER FUNCTION
-- =============================================================================

CREATE OR REPLACE FUNCTION cluster_inventory_set_updated_at()
RETURNS trigger AS $$
BEGIN
    NEW.updated_at = clock_timestamp();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;


-- =============================================================================
-- 1. CLUSTER NAMESPACES
-- =============================================================================

CREATE TABLE IF NOT EXISTS cluster_namespaces (
    id              VARCHAR(24)              NOT NULL,
    name            VARCHAR(253)             NOT NULL,
    status          VARCHAR(32)              NOT NULL,
    category        VARCHAR(32)              NOT NULL,
    k8s_created_at  TIMESTAMP WITH TIME ZONE,
    labels          JSONB                    NOT NULL DEFAULT '{}'::jsonb,

    last_seen_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT pk_cluster_namespaces
        PRIMARY KEY (id),

    CONSTRAINT uq_cluster_namespaces_name
        UNIQUE (name)
);

CREATE INDEX IF NOT EXISTS idx_cluster_namespaces_category
    ON cluster_namespaces (category);

CREATE INDEX IF NOT EXISTS idx_cluster_namespaces_last_seen
    ON cluster_namespaces (last_seen_at);

CREATE TRIGGER trg_cluster_namespaces_updated_at
    BEFORE UPDATE ON cluster_namespaces
    FOR EACH ROW
    EXECUTE FUNCTION cluster_inventory_set_updated_at();


-- =============================================================================
-- 2. CLUSTER WORKLOADS
-- =============================================================================

CREATE TABLE IF NOT EXISTS cluster_workloads (
    id                  VARCHAR(24)              NOT NULL,
    namespace           VARCHAR(253)             NOT NULL,
    name                VARCHAR(253)             NOT NULL,

    -- DEPLOYMENT, STATEFULSET, DAEMONSET, JOB,
    -- CRONJOB, DEPLOYMENTCONFIG, etc.
    kind                VARCHAR(32)              NOT NULL,

    -- Kubernetes API group. Empty string for core API resources.
    api_group           VARCHAR(253)             NOT NULL DEFAULT '',

    status              VARCHAR(32)              NOT NULL,

    desired_replicas    INT                      NOT NULL DEFAULT 0,
    ready_replicas      INT                      NOT NULL DEFAULT 0,
    available_replicas  INT                      NOT NULL DEFAULT 0,

    k8s_created_at      TIMESTAMP WITH TIME ZONE,
    labels              JSONB                    NOT NULL DEFAULT '{}'::jsonb,

    last_seen_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT pk_cluster_workloads
        PRIMARY KEY (id),

    CONSTRAINT uq_cluster_workloads_identity
        UNIQUE (namespace, kind, api_group, name),

    CONSTRAINT ck_cluster_workloads_replicas_non_negative
        CHECK (
            desired_replicas >= 0
            AND ready_replicas >= 0
            AND available_replicas >= 0
        )
);

CREATE INDEX IF NOT EXISTS idx_cluster_workloads_kind
    ON cluster_workloads (kind);

CREATE INDEX IF NOT EXISTS idx_cluster_workloads_namespace
    ON cluster_workloads (namespace);

CREATE INDEX IF NOT EXISTS idx_cluster_workloads_last_seen
    ON cluster_workloads (last_seen_at);

CREATE TRIGGER trg_cluster_workloads_updated_at
    BEFORE UPDATE ON cluster_workloads
    FOR EACH ROW
    EXECUTE FUNCTION cluster_inventory_set_updated_at();


-- =============================================================================
-- 3. CLUSTER PODS
-- =============================================================================

CREATE TABLE IF NOT EXISTS cluster_pods (
    id                  VARCHAR(24)              NOT NULL,

    namespace           VARCHAR(253)             NOT NULL,
    name                VARCHAR(253)             NOT NULL,

    -- Owning workload. NULL for standalone Pods or
    -- until the corresponding workload is discovered.
    workload_id         VARCHAR(24),

    status              VARCHAR(32)              NOT NULL,

    node_name           VARCHAR(253),
    pod_ip              VARCHAR(45),
    host_ip             VARCHAR(45),
    qos_class           VARCHAR(32),

    -- Array of container information:
    -- { name, image, ready, restartCount, state,
    --   resourcesRequests, resourcesLimits }
    containers          JSONB                    NOT NULL DEFAULT '[]'::jsonb,

    labels              JSONB                    NOT NULL DEFAULT '{}'::jsonb,

    k8s_created_at      TIMESTAMP WITH TIME ZONE,
    start_time          TIMESTAMP WITH TIME ZONE,

    last_seen_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT pk_cluster_pods
        PRIMARY KEY (id),

    CONSTRAINT uq_cluster_pods_identity
        UNIQUE (namespace, name),

    CONSTRAINT fk_cluster_pods_workload
        FOREIGN KEY (workload_id)
        REFERENCES cluster_workloads (id)
        ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_cluster_pods_namespace
    ON cluster_pods (namespace);

CREATE INDEX IF NOT EXISTS idx_cluster_pods_workload
    ON cluster_pods (workload_id);

CREATE INDEX IF NOT EXISTS idx_cluster_pods_status
    ON cluster_pods (status);

CREATE INDEX IF NOT EXISTS idx_cluster_pods_node
    ON cluster_pods (node_name);

CREATE INDEX IF NOT EXISTS idx_cluster_pods_last_seen
    ON cluster_pods (last_seen_at);

CREATE TRIGGER trg_cluster_pods_updated_at
    BEFORE UPDATE ON cluster_pods
    FOR EACH ROW
    EXECUTE FUNCTION cluster_inventory_set_updated_at();
