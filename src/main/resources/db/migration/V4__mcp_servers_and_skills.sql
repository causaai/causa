-- =============================================================================
-- Causa Backend - Bring Your Own MCP: servers, tools and skills
-- Flyway Migration: V4
-- PostgreSQL 14+
--
-- Replaces the static mcp.json file as the runtime source of MCP config.
-- On first start an empty mcp_servers table is seeded from the configured
-- mcp.json (causa.mcp.config-file), so existing deployments keep working.
--
-- ID convention (VARCHAR(24), same as external_configs / llm_configs):
--   mcp_servers → mcp_srv_<16>
--   mcp_tools   → mcp_tol_<16>
--   mcp_skills  → mcp_skl_<16>
-- =============================================================================


-- =============================================================================
-- 1. MCP SERVERS TABLE
--    One row per MCP server. Transport-specific settings live in
--    connection_config so new transports (e.g. local STDIO servers) need no
--    schema change:
--      STREAMABLE_HTTP → { "url", "headers": {..}, "healthCheck": { "url", "timeoutMs" } }
--      STDIO (future)  → { "command", "args": [..], "env": {..}, "cwd" }
--    Secret header / env values are kept apart in auth_config, AES-256-GCM
--    encrypted, and masked on read:
--      { "headers": { "Authorization": "<enc>" }, "env": { "GITHUB_TOKEN": "<enc>" } }
-- =============================================================================

CREATE TABLE IF NOT EXISTS mcp_servers (
    id                VARCHAR(24)              NOT NULL,   -- mcp_srv_<16-alphanumeric>
    name              VARCHAR(128)             NOT NULL,   -- e.g. "kubernetes", "github"; referenced by collectors
    description       TEXT,
    transport         VARCHAR(32)              NOT NULL,   -- STREAMABLE_HTTP | STDIO
    connection_config JSONB                    NOT NULL,
    auth_config       JSONB,
    timeout_ms        INTEGER                  NOT NULL DEFAULT 10000,
    is_optional       BOOLEAN                  NOT NULL DEFAULT TRUE,   -- if true, DOWN never degrades overall health
    is_active         BOOLEAN                  NOT NULL DEFAULT TRUE,
    additional_config JSONB,                                -- server metadata, referenced from tool arguments as metadata.<key>
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_mcp_servers      PRIMARY KEY (id),
    CONSTRAINT uq_mcp_servers_name UNIQUE (name),
    CONSTRAINT ck_mcp_servers_timeout_positive CHECK (timeout_ms > 0)
);


-- =============================================================================
-- 2. MCP TOOLS TABLE
--    One row per tool exposed by a server. Catalog fields (description,
--    input_schema, annotations) come from the MCP tools/list handshake.
--    bindings holds the tool calls Causa makes on every alert. One tool can be
--    called several times with different arguments, e.g. pods_log for current
--    and previous logs:
--      [ { "contextKey": "POD_LOGS", "description": "..",
--          "arguments": { "name": "<podName token>", "previous": "false" } } ]
--    A tool with no bindings is only catalogued (available for LLM tool use).
-- =============================================================================

CREATE TABLE IF NOT EXISTS mcp_tools (
    id           VARCHAR(24)              NOT NULL,   -- mcp_tol_<16-alphanumeric>
    server_id    VARCHAR(24)              NOT NULL,
    name         VARCHAR(255)             NOT NULL,
    description  TEXT,
    input_schema JSONB,                               -- JSON Schema from tools/list; NULL until first sync
    annotations  JSONB,                               -- MCP hints: readOnlyHint, destructiveHint, ...
    is_enabled   BOOLEAN                  NOT NULL DEFAULT TRUE,
    bindings     JSONB                    NOT NULL DEFAULT '[]'::jsonb,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_mcp_tools             PRIMARY KEY (id),
    CONSTRAINT uq_mcp_tools_server_name UNIQUE (server_id, name),
    CONSTRAINT fk_mcp_tools_server      FOREIGN KEY (server_id) REFERENCES mcp_servers (id) ON DELETE CASCADE
);


-- =============================================================================
-- 3. MCP SKILLS TABLE
--    Uploaded Markdown skill files (same format as src/main/resources/skills/*/SKILL.md).
--    name and description come from the YAML front matter. name is globally
--    unique because the LLM activates skills by name.
--    server_id is nullable: NULL means a global skill not tied to one MCP server.
--    A server's skills are offered to the LLM only while that server is active.
-- =============================================================================

CREATE TABLE IF NOT EXISTS mcp_skills (
    id          VARCHAR(24)              NOT NULL,   -- mcp_skl_<16-alphanumeric>
    server_id   VARCHAR(24),
    name        VARCHAR(128)             NOT NULL,
    description TEXT                     NOT NULL,
    content     TEXT                     NOT NULL,   -- Markdown body without front matter
    file_name   VARCHAR(255),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_mcp_skills        PRIMARY KEY (id),
    CONSTRAINT uq_mcp_skills_name   UNIQUE (name),
    CONSTRAINT fk_mcp_skills_server FOREIGN KEY (server_id) REFERENCES mcp_servers (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_mcp_skills_server ON mcp_skills (server_id);


-- =============================================================================
-- 4. PG LISTEN/NOTIFY — hot reload without restart
--    Reuses notify_config_change() from V1. ConfigCacheListener reloads the
--    MCP registry and the skills catalogue on every pod.
-- =============================================================================

CREATE TRIGGER trg_mcp_servers_notify
    AFTER INSERT OR UPDATE OR DELETE ON mcp_servers
    FOR EACH STATEMENT EXECUTE FUNCTION notify_config_change();

CREATE TRIGGER trg_mcp_tools_notify
    AFTER INSERT OR UPDATE OR DELETE ON mcp_tools
    FOR EACH STATEMENT EXECUTE FUNCTION notify_config_change();

CREATE TRIGGER trg_mcp_skills_notify
    AFTER INSERT OR UPDATE OR DELETE ON mcp_skills
    FOR EACH STATEMENT EXECUTE FUNCTION notify_config_change();
