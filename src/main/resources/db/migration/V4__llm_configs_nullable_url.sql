-- =============================================================================
-- Causa Backend - Make llm_configs.url nullable
-- Flyway Migration: V4
-- PostgreSQL 14+
-- =============================================================================

-- =============================================================================
-- 1. LLM_CONFIGS — DROP NOT NULL ON url
--    Providers such as BOB (CLI-based) and VERTEX_AI (projectId + location)
--    do not use an endpoint URL. Allowing NULL at the DB level lets those
--    providers be configured without a placeholder URL.
--    ALTER COLUMN ... DROP NOT NULL is a metadata-only operation in PostgreSQL
--    (no table rewrite, non-blocking, and safe on existing rows).
--    Per-provider URL requirement is enforced by ConfigRequestValidator.
-- =============================================================================

ALTER TABLE llm_configs
    ALTER COLUMN url DROP NOT NULL;
