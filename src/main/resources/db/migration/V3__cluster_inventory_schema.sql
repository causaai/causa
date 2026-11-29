-- =============================================================================
-- Causa Backend - Cluster Inventory Schema
-- Flyway Migration: V3
-- PostgreSQL 14+
--
-- Cache of live Kubernetes / OpenShift cluster state (namespaces, workloads and
-- telemetry datasources). Populated by the cluster watcher and by on-demand
-- refreshes; read by the inventory API so default queries never hit the
-- Kubernetes API server.
--
-- ID convention: {3-letter}_{3-letter}_{16-char-alphanumeric}  ->  VARCHAR(24)
--   (same two-part style as llm_configs -> llm_cnf_<16>)
--   cluster_namespaces  -> clu_nsp_<16>
--   cluster_workloads   -> clu_wkl_<16>
--   cluster_datasources -> clu_dts_<16>
--
-- IDs are generated and validated by the application layer (IdUtils).
--
-- Design notes:
--   * Each table has a natural unique key so the repository can do atomic
--     INSERT ... ON CONFLICT upserts. Watch events arrive at high frequency
--     and concurrently; upserts avoid read-then-write races.
--   * No foreign keys between the tables. Watch events can arrive out of order
--     (e.g. a Deployment event before its Namespace event) and an FK would make
--     those upserts fail. Namespace is stored as a plain name column.
--   * last_seen_at is refreshed on every upsert. Reconciliation purges rows whose
--     last_seen_at is older than the start of the reconciling sync.
--     It uses clock_timestamp() (real wall-clock time), NOT CURRENT_TIMESTAMP, which
--     is frozen at transaction start: a watch-event transaction that began before the
--     sync marker but committed after it would otherwise record an older last_seen_at
--     and have a just-observed resource purged. Upserts must therefore also set
--     last_seen_at = clock_timestamp() in their ON CONFLICT ... DO UPDATE clause, and
--     the sync marker must be taken from the database clock (SELECT clock_timestamp()),
--     not the application clock, so both sides compare the same clock.
--     The marker must also be taken BEFORE the cluster is listed: every resource that is
--     live when the sync lists the cluster is then upserted after the marker (last_seen_at
--     > marker), and any resource created later arrives as a watch event after the marker.
--     So only resources that are really gone from the cluster keep an older last_seen_at.
--   * k8s_created_at is the resource's creationTimestamp from the cluster;
--     created_at / updated_at track the cache row itself. updated_at is
--     maintained by a BEFORE UPDATE trigger, so upserts (ON CONFLICT DO UPDATE)
--     never leave it at its insert-time default. The trigger and the created_at /
--     updated_at defaults use clock_timestamp() (not CURRENT_TIMESTAMP, which is frozen
--     at transaction start) so a transaction that waited on a row lock cannot write an
--     older updated_at over a newer one, and rows inserted by a long transaction get
--     their real insert time.
-- =============================================================================


-- =============================================================================
-- 0. SHARED TRIGGER FUNCTION
-- =============================================================================

CREATE OR REPLACE FUNCTION cluster_inventory_set_updated_at() RETURNS trigger AS $$
BEGIN
    NEW.updated_at = clock_timestamp();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;


-- =============================================================================
-- 1. CLUSTER NAMESPACES
-- =============================================================================

CREATE TABLE IF NOT EXISTS cluster_namespaces (
    id            VARCHAR(24)              NOT NULL,
    name          VARCHAR(253)             NOT NULL,   -- DNS-1123 label/subdomain max length
    status        VARCHAR(32)              NOT NULL,   -- Active, Terminating
    category      VARCHAR(32)              NOT NULL,   -- Application, Observability, Causa Control Plane, OpenShift System, System
    k8s_created_at TIMESTAMP WITH TIME ZONE,
    labels        JSONB                    NOT NULL DEFAULT '{}'::jsonb,
    last_seen_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT pk_cluster_namespaces      PRIMARY KEY (id),
    CONSTRAINT uq_cluster_namespaces_name UNIQUE (name)
);

CREATE INDEX IF NOT EXISTS idx_cluster_namespaces_category  ON cluster_namespaces (category);
CREATE INDEX IF NOT EXISTS idx_cluster_namespaces_last_seen ON cluster_namespaces (last_seen_at);

CREATE TRIGGER trg_cluster_namespaces_updated_at
    BEFORE UPDATE ON cluster_namespaces
    FOR EACH ROW EXECUTE FUNCTION cluster_inventory_set_updated_at();


-- =============================================================================
-- 2. CLUSTER WORKLOADS
-- =============================================================================

CREATE TABLE IF NOT EXISTS cluster_workloads (
    id                  VARCHAR(24)              NOT NULL,
    namespace           VARCHAR(253)             NOT NULL,
    name                VARCHAR(253)             NOT NULL,
    kind                VARCHAR(32)              NOT NULL,   -- DEPLOYMENT, STATEFULSET, DAEMONSET, POD, JOB, CRONJOB, DEPLOYMENTCONFIG ...
    -- Kubernetes API group of the resource (apps, batch, apps.openshift.io ...).
    -- Empty string for the core group (Pods); NOT NULL so the unique key below works,
    -- since NULLs are distinct in unique constraints and would defeat ON CONFLICT.
    api_group           VARCHAR(253)             NOT NULL DEFAULT '',
    status              VARCHAR(32)              NOT NULL,   -- e.g. Healthy, Degraded, Running, Pending ...
    desired_replicas    INT                      NOT NULL DEFAULT 0,
    ready_replicas      INT                      NOT NULL DEFAULT 0,
    available_replicas  INT                      NOT NULL DEFAULT 0,
    k8s_created_at      TIMESTAMP WITH TIME ZONE,
    labels              JSONB                    NOT NULL DEFAULT '{}'::jsonb,
    -- Array of { name, image, ready, restartCount, resourcesRequests, resourcesLimits }
    containers          JSONB                    NOT NULL DEFAULT '[]'::jsonb,
    pod_names           JSONB                    NOT NULL DEFAULT '[]'::jsonb,
    last_seen_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT pk_cluster_workloads           PRIMARY KEY (id),
    CONSTRAINT uq_cluster_workloads_identity  UNIQUE (namespace, kind, api_group, name),
    CONSTRAINT ck_cluster_workloads_replicas_non_negative
        CHECK (desired_replicas >= 0 AND ready_replicas >= 0 AND available_replicas >= 0)
);

-- The unique constraint above also serves (namespace) and (namespace, kind) prefix lookups.
CREATE INDEX IF NOT EXISTS idx_cluster_workloads_kind      ON cluster_workloads (kind);
CREATE INDEX IF NOT EXISTS idx_cluster_workloads_last_seen ON cluster_workloads (last_seen_at);

CREATE TRIGGER trg_cluster_workloads_updated_at
    BEFORE UPDATE ON cluster_workloads
    FOR EACH ROW EXECUTE FUNCTION cluster_inventory_set_updated_at();


-- =============================================================================
-- 3. CLUSTER DATASOURCES (telemetry / observability backends)
-- =============================================================================

CREATE TABLE IF NOT EXISTS cluster_datasources (
    id               VARCHAR(24)              NOT NULL,
    namespace        VARCHAR(253)             NOT NULL,
    name             VARCHAR(253)             NOT NULL,
    type             VARCHAR(64)              NOT NULL,   -- PROMETHEUS, ALERTMANAGER, GRAFANA, CAUSA_MCP_SERVER ...
    status           VARCHAR(32)              NOT NULL,
    provider         VARCHAR(128),
    -- { serviceName, namespace, port, protocol, clusterIp, nodePort, url }
    endpoint         JSONB,
    labels           JSONB                    NOT NULL DEFAULT '{}'::jsonb,
    k8s_created_at   TIMESTAMP WITH TIME ZONE,
    last_seen_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT pk_cluster_datasources          PRIMARY KEY (id),
    CONSTRAINT uq_cluster_datasources_identity UNIQUE (namespace, type, name)
);

CREATE INDEX IF NOT EXISTS idx_cluster_datasources_type      ON cluster_datasources (type);
CREATE INDEX IF NOT EXISTS idx_cluster_datasources_last_seen ON cluster_datasources (last_seen_at);

CREATE TRIGGER trg_cluster_datasources_updated_at
    BEFORE UPDATE ON cluster_datasources
    FOR EACH ROW EXECUTE FUNCTION cluster_inventory_set_updated_at();
