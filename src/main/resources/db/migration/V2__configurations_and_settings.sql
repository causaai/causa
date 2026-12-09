-- =============================================================================
-- Causa Backend - Configurations & Settings Schema
-- Flyway Migration: V2
-- PostgreSQL 14+
--
-- ID conventions:
--   generic_configs  → cnfg_<16-alphanumeric>  → VARCHAR(21)
--   external_configs → ext_cnf_<16-alphanumeric> → VARCHAR(24)
--   llm_configs      → llm_cnf_<16-alphanumeric> → VARCHAR(24)
-- =============================================================================


-- =============================================================================
-- 1. GENERIC CONFIGS TABLE
--    Global Cluster Run Parameters & Microservice States
-- =============================================================================

CREATE TABLE IF NOT EXISTS generic_configs (
    id           VARCHAR(21)  NOT NULL,
    config_key   VARCHAR(255) NOT NULL,
    config_value TEXT         NOT NULL,
    is_encrypted BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_generic_configs PRIMARY KEY (id),
    CONSTRAINT uq_generic_configs_key UNIQUE (config_key)
);


-- =============================================================================
-- 2. EXTERNAL CONFIGS TABLE
--    Covers both Observability (DATADOG | INSTANA | OTHER) and
--    Integration (SLACK | JIRA | GITHUB) platforms via category discriminator.
--    UNIQUE(platform, name) — multiple named configs per platform allowed.
-- =============================================================================

CREATE TABLE IF NOT EXISTS external_configs (
    id                VARCHAR(24)              NOT NULL,
    category          VARCHAR(32)              NOT NULL,   -- OBSERVABILITY | INTEGRATION
    platform          VARCHAR(64)              NOT NULL,   -- DATADOG | INSTANA | OTHER | SLACK | JIRA | GITHUB
    name              VARCHAR(128)             NOT NULL,   -- user-defined label, e.g. "instana-prod"
    url               TEXT,
    is_active         BOOLEAN                  NOT NULL DEFAULT TRUE,
    auth_config       JSONB                    NOT NULL,
    additional_config JSONB,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_external_configs           PRIMARY KEY (id),
    CONSTRAINT uq_external_configs_plat_name UNIQUE (platform, name)
);

CREATE INDEX IF NOT EXISTS idx_external_configs_category ON external_configs (category);
CREATE INDEX IF NOT EXISTS idx_external_configs_active   ON external_configs (category, is_active);


-- =============================================================================
-- 3. LLM CONFIGS TABLE
--    One row per provider. UNIQUE(provider).
--    Only one is_active=true at a time — enforced at DB level via partial unique index.
-- =============================================================================

CREATE TABLE IF NOT EXISTS llm_configs (
    id                VARCHAR(24)              NOT NULL,
    provider          VARCHAR(64)              NOT NULL,   -- OPENAI | ANTHROPIC | AZURE_OPENAI | WATSONX | VERTEX_AI
    url               TEXT                     NOT NULL,   -- LLM API endpoint URL
    models            TEXT[]                   NOT NULL,   -- e.g. {gpt-4o, gpt-4o-mini}
    temperature       NUMERIC(4,2),
    max_tokens        INTEGER,
    timeout_ms        INTEGER,
    is_active         BOOLEAN                  NOT NULL DEFAULT TRUE,
    auth_config       JSONB                    NOT NULL,
    additional_config JSONB,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_llm_configs      PRIMARY KEY (id),
    CONSTRAINT uq_llm_configs_prov UNIQUE (provider)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_llm_configs_single_active ON llm_configs (is_active) WHERE is_active = TRUE;


-- =============================================================================
-- 4. PG LISTEN/NOTIFY FOR DISTRIBUTED CONFIG CACHE INVALIDATION
-- =============================================================================

-- Notify function: broadcasts cache invalidation events
CREATE OR REPLACE FUNCTION notify_config_change() RETURNS trigger AS $$
BEGIN
    PERFORM pg_notify('config_cache_channel', 'reload');
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

-- Triggers: fire after any modification to configuration tables
CREATE TRIGGER trg_generic_config_notify
    AFTER INSERT OR UPDATE OR DELETE ON generic_configs
    FOR EACH STATEMENT EXECUTE FUNCTION notify_config_change();

CREATE TRIGGER trg_llm_config_notify
    AFTER INSERT OR UPDATE OR DELETE ON llm_configs
    FOR EACH STATEMENT EXECUTE FUNCTION notify_config_change();

CREATE TRIGGER trg_external_config_notify
    AFTER INSERT OR UPDATE OR DELETE ON external_configs
    FOR EACH STATEMENT EXECUTE FUNCTION notify_config_change();
