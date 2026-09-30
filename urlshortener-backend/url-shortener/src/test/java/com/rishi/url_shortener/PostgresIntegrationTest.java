package com.rishi.url_shortener;

import com.rishi.url_shortener.config.TestcontainersConfig;
import com.rishi.url_shortener.entity.Link;
import com.rishi.url_shortener.entity.LinkAnalyticsDaily;
import com.rishi.url_shortener.repository.LinkAnalyticsDailyRepository;
import com.rishi.url_shortener.repository.LinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Dedicated PostgreSQL integration tests using a real PostgreSQL container.
 * Tests the Link and LinkAnalyticsDaily data model, repository queries,
 * constraints, indexes, and transactional behavior.
 */
@SpringBootTest
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
public class PostgresIntegrationTest {

    @Autowired
    private LinkRepository linkRepository;

    @Autowired
    private LinkAnalyticsDailyRepository analyticsRepository;

    @BeforeEach
    void setUp() {
        analyticsRepository.deleteAll();
        linkRepository.deleteAll();
    }

    // ────────────────────────────────────────────────────────────────
    //  Link CRUD Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testCreateAndRetrieveLink() {
        Link link = Link.builder()
                .shortCode("pg-test")
                .longUrl("https://example.com/postgres")
                .title("Postgres Test Link")
                .isActive(true)
                .isPrivate(false)
                .clickCount(0L)
                .build();

        Link saved = linkRepository.save(link);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();

        Optional<Link> retrieved = linkRepository.findByShortCode("pg-test");
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getLongUrl()).isEqualTo("https://example.com/postgres");
        assertThat(retrieved.get().getTitle()).isEqualTo("Postgres Test Link");
    }

    @Test
    void testFindByShortCodeReturnsEmptyForNonexistent() {
        Optional<Link> result = linkRepository.findByShortCode("does-not-exist");
        assertThat(result).isEmpty();
    }

    @Test
    void testExistsByShortCode() {
        linkRepository.save(Link.builder()
                .shortCode("exists-test")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build());

        assertThat(linkRepository.existsByShortCode("exists-test")).isTrue();
        assertThat(linkRepository.existsByShortCode("nope")).isFalse();
    }

    // ────────────────────────────────────────────────────────────────
    //  Unique Constraint Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testUniqueShortCodeConstraint() {
        linkRepository.save(Link.builder()
                .shortCode("unique-code")
                .longUrl("https://example.com/first")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build());

        Link duplicate = Link.builder()
                .shortCode("unique-code")
                .longUrl("https://example.com/second")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build();

        assertThatThrownBy(() -> linkRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ────────────────────────────────────────────────────────────────
    //  Atomic Click Increment Test
    // ────────────────────────────────────────────────────────────────

    @Test
    @Transactional
    void testAtomicClickCountIncrement() {
        Link link = linkRepository.save(Link.builder()
                .shortCode("click-test")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build());

        assertThat(link.getClickCount()).isZero();

        // Increment 3 times
        linkRepository.incrementClickCount("click-test");
        linkRepository.incrementClickCount("click-test");
        linkRepository.incrementClickCount("click-test");

        // Re-fetch from database to see atomic updates
        Link refreshed = linkRepository.findByShortCode("click-test").orElseThrow();
        assertThat(refreshed.getClickCount()).isEqualTo(3L);
    }

    // ────────────────────────────────────────────────────────────────
    //  Search Query Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testSearchLinksByShortCode() {
        linkRepository.save(Link.builder()
                .shortCode("search-alpha").longUrl("https://alpha.com")
                .isActive(true).isPrivate(false).clickCount(0L).build());
        linkRepository.save(Link.builder()
                .shortCode("search-beta").longUrl("https://beta.com")
                .isActive(true).isPrivate(false).clickCount(0L).build());
        linkRepository.save(Link.builder()
                .shortCode("other").longUrl("https://other.com")
                .isActive(true).isPrivate(false).clickCount(0L).build());

        List<Link> results = linkRepository.searchLinks("search", PageRequest.of(0, 10)).getContent();
        assertThat(results).hasSize(2);
    }

    @Test
    void testSearchLinksByUrl() {
        linkRepository.save(Link.builder()
                .shortCode("url-search-1").longUrl("https://github.com/project")
                .isActive(true).isPrivate(false).clickCount(0L).build());
        linkRepository.save(Link.builder()
                .shortCode("url-search-2").longUrl("https://gitlab.com/repo")
                .isActive(true).isPrivate(false).clickCount(0L).build());

        List<Link> results = linkRepository.searchLinks("github", PageRequest.of(0, 10)).getContent();
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getShortCode()).isEqualTo("url-search-1");
    }

    @Test
    void testSearchLinksByTitle() {
        linkRepository.save(Link.builder()
                .shortCode("title-1").longUrl("https://example.com")
                .title("Marketing Campaign").isActive(true).isPrivate(false).clickCount(0L).build());
        linkRepository.save(Link.builder()
                .shortCode("title-2").longUrl("https://example.com")
                .title("Product Launch").isActive(true).isPrivate(false).clickCount(0L).build());

        List<Link> results = linkRepository.searchLinks("campaign", PageRequest.of(0, 10)).getContent();
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("Marketing Campaign");
    }

    @Test
    void testSearchIsCaseInsensitive() {
        linkRepository.save(Link.builder()
                .shortCode("case-test").longUrl("https://EXAMPLE.COM/PATH")
                .isActive(true).isPrivate(false).clickCount(0L).build());

        List<Link> results = linkRepository.searchLinks("example.com", PageRequest.of(0, 10)).getContent();
        assertThat(results).hasSize(1);
    }

    // ────────────────────────────────────────────────────────────────
    //  Link Expiry Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testLinkExpiryDetection() {
        Link expired = Link.builder()
                .shortCode("exp-test")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .expiresAt(Instant.now().minus(1, ChronoUnit.DAYS))
                .build();
        linkRepository.save(expired);

        Link retrieved = linkRepository.findByShortCode("exp-test").orElseThrow();
        assertThat(retrieved.isExpired()).isTrue();
    }

    @Test
    void testLinkNotExpiredYet() {
        Link notExpired = Link.builder()
                .shortCode("not-exp")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .expiresAt(Instant.now().plus(7, ChronoUnit.DAYS))
                .build();
        linkRepository.save(notExpired);

        Link retrieved = linkRepository.findByShortCode("not-exp").orElseThrow();
        assertThat(retrieved.isExpired()).isFalse();
    }

    @Test
    void testLinkWithNoExpiry() {
        Link noExpiry = Link.builder()
                .shortCode("no-exp")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build();
        linkRepository.save(noExpiry);

        Link retrieved = linkRepository.findByShortCode("no-exp").orElseThrow();
        assertThat(retrieved.isExpired()).isFalse();
    }

    // ────────────────────────────────────────────────────────────────
    //  Daily Analytics Upsert Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    @Transactional
    void testAnalyticsUpsertIncrements() {
        Link link = linkRepository.save(Link.builder()
                .shortCode("analytics-test")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build());

        LocalDate today = LocalDate.now();

        // First click
        analyticsRepository.upsertClickEvent(link.getId(), today, "US", "DESKTOP", "direct");

        // Second click (same combination → should increment, not create new row)
        analyticsRepository.upsertClickEvent(link.getId(), today, "US", "DESKTOP", "direct");

        // Different device → new row
        analyticsRepository.upsertClickEvent(link.getId(), today, "US", "MOBILE", "twitter.com");

        List<LinkAnalyticsDaily> stats = analyticsRepository.findByLinkIdOrderByDateDesc(link.getId());
        assertThat(stats).hasSize(2);

        // Verify the upserted count for desktop/direct
        LinkAnalyticsDaily desktopStat = stats.stream()
                .filter(s -> "DESKTOP".equals(s.getDeviceType()))
                .findFirst().orElseThrow();
        assertThat(desktopStat.getClickCount()).isEqualTo(2L);

        // Verify mobile stat has count 1
        LinkAnalyticsDaily mobileStat = stats.stream()
                .filter(s -> "MOBILE".equals(s.getDeviceType()))
                .findFirst().orElseThrow();
        assertThat(mobileStat.getClickCount()).isEqualTo(1L);
    }

    @Test
    @Transactional
    void testAnalyticsDifferentDatesCreateSeparateRows() {
        Link link = linkRepository.save(Link.builder()
                .shortCode("date-test")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build());

        analyticsRepository.upsertClickEvent(link.getId(), LocalDate.now(), "US", "DESKTOP", "direct");
        analyticsRepository.upsertClickEvent(link.getId(), LocalDate.now().minusDays(1), "US", "DESKTOP", "direct");

        List<LinkAnalyticsDaily> stats = analyticsRepository.findByLinkIdOrderByDateDesc(link.getId());
        assertThat(stats).hasSize(2);
        // Newest date first
        assertThat(stats.get(0).getDate()).isEqualTo(LocalDate.now());
        assertThat(stats.get(1).getDate()).isEqualTo(LocalDate.now().minusDays(1));
    }

    // ────────────────────────────────────────────────────────────────
    //  Cascade Delete Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    @Transactional
    void testDeleteAnalyticsByLinkId() {
        Link link = linkRepository.save(Link.builder()
                .shortCode("del-analytics")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build());

        analyticsRepository.upsertClickEvent(link.getId(), LocalDate.now(), "US", "DESKTOP", "direct");
        analyticsRepository.upsertClickEvent(link.getId(), LocalDate.now(), "IN", "MOBILE", "twitter.com");

        assertThat(analyticsRepository.findByLinkIdOrderByDateDesc(link.getId())).hasSize(2);

        analyticsRepository.deleteByLinkId(link.getId());

        assertThat(analyticsRepository.findByLinkIdOrderByDateDesc(link.getId())).isEmpty();
    }

    // ────────────────────────────────────────────────────────────────
    //  Private Link Password Storage Test
    // ────────────────────────────────────────────────────────────────

    @Test
    void testPrivateLinkPasswordHashStorage() {
        Link link = Link.builder()
                .shortCode("private-pg")
                .longUrl("https://secret.example.com")
                .isActive(true)
                .isPrivate(true)
                .passwordHash("$2a$10$dummyhashvaluefortest1234567890")
                .clickCount(0L)
                .build();

        linkRepository.save(link);

        Link retrieved = linkRepository.findByShortCode("private-pg").orElseThrow();
        assertThat(retrieved.getIsPrivate()).isTrue();
        assertThat(retrieved.getPasswordHash()).startsWith("$2a$10$");
    }

    // ────────────────────────────────────────────────────────────────
    //  Timestamp Lifecycle Hooks Test
    // ────────────────────────────────────────────────────────────────

    @Test
    void testCreatedAtAndUpdatedAtAreAutoPopulated() {
        Link link = Link.builder()
                .shortCode("timestamp-test")
                .longUrl("https://example.com")
                .isActive(true).isPrivate(false).clickCount(0L)
                .build();

        Link saved = linkRepository.save(link);

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getCreatedAt()).isEqualTo(saved.getUpdatedAt());

        // Update the link
        saved.setTitle("Updated");
        Link updated = linkRepository.save(saved);

        assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(updated.getCreatedAt());
    }
}
