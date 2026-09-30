package com.rishi.url_shortener.repository;

import com.rishi.url_shortener.entity.Link;
import com.rishi.url_shortener.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Spring Data JPA repository for the Link entity.
 * Supports paginated queries for dashboard listing.
 */
@Repository
public interface LinkRepository extends JpaRepository<Link, Long> {

    Optional<Link> findByShortCode(String shortCode);

    boolean existsByShortCode(String shortCode);

    /**
     * Atomically increment click count — avoids lost updates under concurrent traffic.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Link l SET l.clickCount = l.clickCount + 1 WHERE l.shortCode = :code")
    void incrementClickCount(@Param("code") String shortCode);

    /**
     * Search links by short code, long URL, or title (case-insensitive).
     * Returns a paginated result.
     */
    @Query("SELECT l FROM Link l WHERE " +
           "LOWER(l.shortCode) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(l.longUrl) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(l.title) LIKE LOWER(CONCAT('%', :query, '%'))")
    Page<Link> searchLinks(@Param("query") String query, Pageable pageable);

    // ── Owner-scoped queries for multi-tenancy ──────────────────

    /**
     * Find all links belonging to a specific user (paginated).
     */
    Page<Link> findAllByUser(User user, Pageable pageable);

    /**
     * Search links belonging to a specific user by short code, long URL, or title.
     */
    @Query("SELECT l FROM Link l WHERE l.user = :user AND (" +
           "LOWER(l.shortCode) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(l.longUrl) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(l.title) LIKE LOWER(CONCAT('%', :query, '%')))")
    Page<Link> searchLinksByUser(@Param("user") User user, @Param("query") String query, Pageable pageable);
}
