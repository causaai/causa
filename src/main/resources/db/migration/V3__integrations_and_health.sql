-- =============================================================================
-- Causa Backend - Integrations & System Health Schema
-- Flyway Migration: V3
-- PostgreSQL 14+
--
-- ID conventions:
--   integrations  → intg_<16-alphanumeric>  → VARCHAR(21)
--   health_checks → hchk_<16-alphanumeric>  → VARCHAR(21)
-- =============================================================================


-- =============================================================================
-- 1. INTEGRATIONS TABLE (Slack, Jira, Datadog Target Configurations)
-- =============================================================================

CREATE TABLE IF NOT EXISTS integrations (
    id              VARCHAR(21)  NOT NULL,
    target_platform VARCHAR(64)  NOT NULL,   -- JIRA, SLACK, DATADOG, GITHUB
    target_details  JSONB        NOT NULL,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_integrations          PRIMARY KEY (id),
    CONSTRAINT uq_integrations_platform UNIQUE (target_platform)
);


-- =============================================================================
-- 2. HEALTH CHECKS TABLE (Causa Engine Metrics & Downstream Heartbeats)
-- =============================================================================

CREATE TABLE IF NOT EXISTS health_checks (
    id             VARCHAR(21)              NOT NULL,
    overall_status VARCHAR(32)              NOT NULL,   -- UP, DEGRADED, DOWN
    component_info JSONB                    NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_health_checks PRIMARY KEY (id)
);

-- Crucial for the 15-day pruning process execution window
CREATE INDEX IF NOT EXISTS idx_health_cleanup ON health_checks (created_at);
