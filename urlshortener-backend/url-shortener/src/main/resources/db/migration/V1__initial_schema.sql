-- ═══════════════════════════════════════════════════════════════
--  V1 — Initial Schema
--  Creates the links and link_analytics_daily tables matching
--  the existing Hibernate entity definitions exactly.
-- ═══════════════════════════════════════════════════════════════

-- ─── Links table ────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS links (
    id              BIGSERIAL       PRIMARY KEY,
    short_code      VARCHAR(20)     NOT NULL,
    long_url        TEXT            NOT NULL,
    title           VARCHAR(200),
    is_active       BOOLEAN         NOT NULL DEFAULT TRUE,
    click_count     BIGINT          NOT NULL DEFAULT 0,
    expires_at      TIMESTAMP WITH TIME ZONE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP WITH TIME ZONE,
    is_private      BOOLEAN         NOT NULL DEFAULT FALSE,
    password_hash   VARCHAR(255),

    CONSTRAINT uq_links_short_code UNIQUE (short_code)
);

-- Indexes matching @Index annotations on the Link entity
CREATE INDEX IF NOT EXISTS idx_links_short_code  ON links (short_code);
CREATE INDEX IF NOT EXISTS idx_links_created_at  ON links (created_at);

-- ─── Link Analytics Daily table ─────────────────────────────
CREATE TABLE IF NOT EXISTS link_analytics_daily (
    id              BIGSERIAL       PRIMARY KEY,
    link_id         BIGINT          NOT NULL REFERENCES links(id),
    date            DATE            NOT NULL,
    click_count     BIGINT          NOT NULL DEFAULT 0,
    country_code    VARCHAR(2),
    device_type     VARCHAR(20),
    referrer_domain VARCHAR(255),

    CONSTRAINT idx_analytics_composite
        UNIQUE (link_id, date, country_code, device_type, referrer_domain)
);

-- Index for fast lookups by link_id
CREATE INDEX IF NOT EXISTS idx_analytics_link_id ON link_analytics_daily (link_id);
