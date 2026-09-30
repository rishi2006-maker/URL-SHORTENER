-- ═══════════════════════════════════════════════════════════════
--  V3 — Search Optimization with pg_trgm GIN Indexes
--  Enables fast LIKE '%query%' searches using trigram matching
--  instead of full sequential scans on short_code, long_url,
--  and title columns.
-- ═══════════════════════════════════════════════════════════════

-- Enable the pg_trgm extension (ships with PostgreSQL by default)
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- GIN trigram indexes for case-insensitive partial-match searches
CREATE INDEX IF NOT EXISTS idx_links_short_code_trgm
    ON links USING gin (short_code gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_links_long_url_trgm
    ON links USING gin (long_url gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_links_title_trgm
    ON links USING gin (title gin_trgm_ops);
