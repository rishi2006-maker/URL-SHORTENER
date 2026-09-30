package com.rishi.url_shortener.repository;

import com.rishi.url_shortener.entity.ClickEvent;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Spring Data MongoDB repository for raw click events.
 * <p>
 * Provides query methods for analytics dashboards and
 * cleanup operations when links are deleted.
 */
@Repository
public interface ClickEventRepository extends MongoRepository<ClickEvent, String> {

    /**
     * Finds all click events for a specific link, newest first.
     * Used for granular per-click analytics on the dashboard.
     */
    List<ClickEvent> findByLinkIdOrderByTimestampDesc(Long linkId);

    /**
     * Finds all click events by short code.
     * Useful for lookups when only the short code is known.
     */
    List<ClickEvent> findByShortCode(String shortCode);

    /**
     * Finds click events for a link within a time range.
     * Supports date-filtered analytics queries.
     */
    List<ClickEvent> findByLinkIdAndTimestampBetween(Long linkId, Instant start, Instant end);

    /**
     * Counts total raw click events for a specific link.
     */
    long countByLinkId(Long linkId);

    /**
     * Deletes all click events for a specific link.
     * Called during link deletion to cascade cleanup to MongoDB.
     */
    void deleteByLinkId(Long linkId);

    /**
     * Deletes all click events by short code.
     * Alternative cleanup path when only short code is available.
     */
    void deleteByShortCode(String shortCode);

    /**
     * Deletes all click events older than a specific timestamp.
     * Used by DataPruningService to clean up old events.
     * 
     * @param timestamp the cutoff timestamp
     * @return the number of deleted records
     */
    int deleteByTimestampBefore(Instant timestamp);
}
