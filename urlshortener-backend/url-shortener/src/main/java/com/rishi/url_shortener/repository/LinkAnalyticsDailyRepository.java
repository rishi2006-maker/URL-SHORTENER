package com.rishi.url_shortener.repository;

import com.rishi.url_shortener.entity.LinkAnalyticsDaily;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface LinkAnalyticsDailyRepository extends JpaRepository<LinkAnalyticsDaily, Long> {

    List<LinkAnalyticsDaily> findByLinkIdOrderByDateDesc(Long linkId);

    /**
     * Deletes analytics rows before removing the parent link.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM LinkAnalyticsDaily analytics WHERE analytics.link.id = :linkId")
    void deleteByLinkId(@Param("linkId") Long linkId);

    /**
     * Atomically UPSERTs a click event into the daily analytics table.
     * Uses PostgreSQL native ON CONFLICT syntax.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO link_analytics_daily (link_id, date, country_code, device_type, referrer_domain, click_count)
            VALUES (:linkId, :date, :countryCode, :deviceType, :referrerDomain, 1)
            ON CONFLICT (link_id, date, country_code, device_type, referrer_domain)
            DO UPDATE SET click_count = link_analytics_daily.click_count + 1
            """, nativeQuery = true)
    void upsertClickEvent(
            @Param("linkId") Long linkId,
            @Param("date") LocalDate date,
            @Param("countryCode") String countryCode,
            @Param("deviceType") String deviceType,
            @Param("referrerDomain") String referrerDomain
    );
}
