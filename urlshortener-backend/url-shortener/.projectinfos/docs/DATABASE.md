# DATABASE

The application uses a hybrid database strategy: PostgreSQL for transactional data and aggregated analytics, and MongoDB for high-volume raw event logging.

## Tables (PostgreSQL)

### 1. `links`
Stores the core short URL metadata.
- `id` (BIGSERIAL, Primary Key)
- `short_code` (VARCHAR(20), Unique, Not Null)
- `long_url` (TEXT, Not Null)
- `title` (VARCHAR(200))
- `is_active` (BOOLEAN, Default True)
- `click_count` (BIGINT, Default 0)
- `expires_at` (TIMESTAMP WITH TIME ZONE)
- `created_at` (TIMESTAMP WITH TIME ZONE, Default NOW())
- `updated_at` (TIMESTAMP WITH TIME ZONE)
- `is_private` (BOOLEAN, Default False)
- `password_hash` (VARCHAR(255))

### 2. `link_analytics_daily`
Stores aggregated daily click counts grouped by dimensions for efficient charting and analytics retrieval.
- `id` (BIGSERIAL, Primary Key)
- `link_id` (BIGINT, Foreign Key to `links.id`)
- `date` (DATE, Not Null)
- `click_count` (BIGINT, Default 0)
- `country_code` (VARCHAR(2))
- `device_type` (VARCHAR(20))
- `referrer_domain` (VARCHAR(255))

## Collections (MongoDB)

### 1. `click_events`
Stores raw click records for every single redirect.
- `_id` (String, Primary Key)
- `shortCode` (String)
- `linkId` (Long)
- `timestamp` (Instant)
- `ipAddress` (String - Hashed for privacy)
- `userAgent`, `browser`, `operatingSystem`, `deviceType` (Strings)
- `referer`, `referrerDomain`, `country`, `city` (Strings)
- `utmSource`, `utmMedium`, `utmCampaign`, `utmTerm`, `utmContent` (Strings)

## Relationships
- A `Link` has a One-to-Many relationship with `LinkAnalyticsDaily`. In PostgreSQL, this is enforced by a Foreign Key (`link_id` REFERENCES `links(id)`).
- A `Link` conceptually has a One-to-Many relationship with MongoDB `ClickEvent` documents via the `linkId` and `shortCode` fields, though this is a logical relationship rather than a strict database constraint across databases.

## ORM usage
- **Spring Data JPA (Hibernate)** maps Java Entities (`@Entity Link`, `@Entity LinkAnalyticsDaily`) to PostgreSQL tables.
- **Spring Data MongoDB** maps `@Document ClickEvent` to the Mongo collection.
- Schema generation is explicitly disabled in Hibernate (`spring.jpa.hibernate.ddl-auto=validate`). Database schema changes are strictly managed via **Flyway** migration scripts (`V1__initial_schema.sql`).

## Transactions
- Methods modifying data are annotated with `@Transactional`. 
- `LinkService.resolveAndTrack` uses `@Transactional` because it conditionally updates click counts in PostgreSQL.
- `AnalyticsService.recordClickAsync` is `@Transactional` to ensure the daily aggregate upsert completes successfully. Note: MongoDB operations in Spring typically run outside the JPA transaction context unless explicitly configured for distributed transactions (which is not evident here).

## Indexes
- `links`: 
  - Unique index on `short_code` (`idx_links_short_code`).
  - Index on `created_at` for sorting (`idx_links_created_at`).
- `link_analytics_daily`: 
  - Index on `link_id` for fast dashboard queries (`idx_analytics_link_id`).
- `click_events` (MongoDB): 
  - Compound index on `linkId` and `timestamp` (descending).
  - TTL (Time-To-Live) index on `timestamp` (expires after 90 days / 7776000 seconds) to automatically purge old raw data.
  - Index on `shortCode`.

## Constraints
- **Uniqueness**: `short_code` in the `links` table.
- **Composite Unique**: `(link_id, date, country_code, device_type, referrer_domain)` in `link_analytics_daily` ensuring exactly one row per dimension combo per day.
- **Foreign Keys**: `link_id` in analytics table references `links(id)`.
- **Not Null**: Enforced on fields like `long_url`, `is_active`, `date`.
