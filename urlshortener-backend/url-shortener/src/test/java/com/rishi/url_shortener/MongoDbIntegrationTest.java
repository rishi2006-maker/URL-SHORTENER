package com.rishi.url_shortener;

import com.rishi.url_shortener.config.TestcontainersConfig;
import com.rishi.url_shortener.entity.ClickEvent;
import com.rishi.url_shortener.repository.ClickEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dedicated MongoDB integration tests using a real MongoDB container.
 * Tests the ClickEvent document model, indexing strategy, repository
 * queries, and data lifecycle per the database_schemas.md specification.
 */
@SpringBootTest
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
public class MongoDbIntegrationTest {

    @Autowired
    private ClickEventRepository clickEventRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    @BeforeEach
    void setUp() {
        clickEventRepository.deleteAll();
    }

    // ────────────────────────────────────────────────────────────────
    //  Document CRUD Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testSaveAndRetrieveClickEvent() {
        ClickEvent event = ClickEvent.builder()
                .shortCode("test-code")
                .linkId(1L)
                .timestamp(Instant.now())
                .ipAddress("a1b2c3d4e5f6")
                .userAgent("TestAgent/1.0")
                .browser("Chrome")
                .operatingSystem("Windows 10/11")
                .deviceType("DESKTOP")
                .referer("https://twitter.com/post")
                .referrerDomain("twitter.com")
                .country("US")
                .city("New York")
                .utmSource("twitter")
                .utmMedium("social")
                .utmCampaign("launch-2026")
                .utmTerm("url-shortener")
                .utmContent("ad-banner")
                .build();

        ClickEvent saved = clickEventRepository.save(event);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getShortCode()).isEqualTo("test-code");
        assertThat(saved.getLinkId()).isEqualTo(1L);
        assertThat(saved.getBrowser()).isEqualTo("Chrome");
        assertThat(saved.getOperatingSystem()).isEqualTo("Windows 10/11");
        assertThat(saved.getUtmSource()).isEqualTo("twitter");
        assertThat(saved.getUtmCampaign()).isEqualTo("launch-2026");
    }

    @Test
    void testSaveClickEventWithNullOptionalFields() {
        ClickEvent event = ClickEvent.builder()
                .shortCode("minimal")
                .linkId(2L)
                .timestamp(Instant.now())
                .deviceType("UNKNOWN")
                .build();

        ClickEvent saved = clickEventRepository.save(event);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getUtmSource()).isNull();
        assertThat(saved.getBrowser()).isNull();
        assertThat(saved.getCity()).isNull();
    }

    // ────────────────────────────────────────────────────────────────
    //  Query Method Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testFindByLinkIdOrderByTimestampDesc() {
        Instant now = Instant.now();

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("query-test").linkId(10L)
                .timestamp(now.minus(2, ChronoUnit.HOURS))
                .deviceType("DESKTOP").build());

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("query-test").linkId(10L)
                .timestamp(now.minus(1, ChronoUnit.HOURS))
                .deviceType("MOBILE").build());

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("query-test").linkId(10L)
                .timestamp(now)
                .deviceType("TABLET").build());

        // Different linkId — should not appear
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("other").linkId(99L)
                .timestamp(now)
                .deviceType("DESKTOP").build());

        List<ClickEvent> events = clickEventRepository.findByLinkIdOrderByTimestampDesc(10L);

        assertThat(events).hasSize(3);
        // Newest first
        assertThat(events.get(0).getDeviceType()).isEqualTo("TABLET");
        assertThat(events.get(1).getDeviceType()).isEqualTo("MOBILE");
        assertThat(events.get(2).getDeviceType()).isEqualTo("DESKTOP");
    }

    @Test
    void testFindByShortCode() {
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("find-me").linkId(20L)
                .timestamp(Instant.now()).deviceType("DESKTOP").build());

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("find-me").linkId(20L)
                .timestamp(Instant.now()).deviceType("MOBILE").build());

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("not-me").linkId(21L)
                .timestamp(Instant.now()).deviceType("DESKTOP").build());

        List<ClickEvent> events = clickEventRepository.findByShortCode("find-me");
        assertThat(events).hasSize(2);
        assertThat(events).allSatisfy(e -> assertThat(e.getShortCode()).isEqualTo("find-me"));
    }

    @Test
    void testFindByLinkIdAndTimestampBetween() {
        Instant now = Instant.now();
        Instant yesterday = now.minus(1, ChronoUnit.DAYS);
        Instant lastWeek = now.minus(7, ChronoUnit.DAYS);

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("range").linkId(30L)
                .timestamp(lastWeek).deviceType("DESKTOP").build());

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("range").linkId(30L)
                .timestamp(yesterday).deviceType("MOBILE").build());

        clickEventRepository.save(ClickEvent.builder()
                .shortCode("range").linkId(30L)
                .timestamp(now).deviceType("TABLET").build());

        // Query for events in the last 2 days only
        List<ClickEvent> events = clickEventRepository.findByLinkIdAndTimestampBetween(
                30L, now.minus(2, ChronoUnit.DAYS), now.plus(1, ChronoUnit.HOURS));

        assertThat(events).hasSize(2);
    }

    @Test
    void testCountByLinkId() {
        for (int i = 0; i < 5; i++) {
            clickEventRepository.save(ClickEvent.builder()
                    .shortCode("count-me").linkId(40L)
                    .timestamp(Instant.now()).deviceType("DESKTOP").build());
        }
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("other").linkId(41L)
                .timestamp(Instant.now()).deviceType("DESKTOP").build());

        assertThat(clickEventRepository.countByLinkId(40L)).isEqualTo(5L);
        assertThat(clickEventRepository.countByLinkId(41L)).isEqualTo(1L);
        assertThat(clickEventRepository.countByLinkId(999L)).isZero();
    }

    // ────────────────────────────────────────────────────────────────
    //  Delete Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testDeleteByLinkId() {
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("del-test").linkId(50L)
                .timestamp(Instant.now()).deviceType("DESKTOP").build());
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("del-test").linkId(50L)
                .timestamp(Instant.now()).deviceType("MOBILE").build());
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("keep-me").linkId(51L)
                .timestamp(Instant.now()).deviceType("DESKTOP").build());

        clickEventRepository.deleteByLinkId(50L);

        assertThat(clickEventRepository.countByLinkId(50L)).isZero();
        assertThat(clickEventRepository.countByLinkId(51L)).isEqualTo(1L);
    }

    @Test
    void testDeleteByShortCode() {
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("del-by-code").linkId(60L)
                .timestamp(Instant.now()).deviceType("DESKTOP").build());
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("del-by-code").linkId(60L)
                .timestamp(Instant.now()).deviceType("MOBILE").build());

        clickEventRepository.deleteByShortCode("del-by-code");

        assertThat(clickEventRepository.findByShortCode("del-by-code")).isEmpty();
    }

    // ────────────────────────────────────────────────────────────────
    //  UTM Parameter Storage Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testUtmParameterStorage() {
        ClickEvent event = ClickEvent.builder()
                .shortCode("utm-store")
                .linkId(70L)
                .timestamp(Instant.now())
                .deviceType("DESKTOP")
                .utmSource("google")
                .utmMedium("cpc")
                .utmCampaign("spring-sale")
                .utmTerm("url shortener")
                .utmContent("hero-banner")
                .build();

        clickEventRepository.save(event);

        List<ClickEvent> events = clickEventRepository.findByShortCode("utm-store");
        assertThat(events).hasSize(1);
        ClickEvent retrieved = events.get(0);
        assertThat(retrieved.getUtmSource()).isEqualTo("google");
        assertThat(retrieved.getUtmMedium()).isEqualTo("cpc");
        assertThat(retrieved.getUtmCampaign()).isEqualTo("spring-sale");
        assertThat(retrieved.getUtmTerm()).isEqualTo("url shortener");
        assertThat(retrieved.getUtmContent()).isEqualTo("hero-banner");
    }

    // ────────────────────────────────────────────────────────────────
    //  Index Verification Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testMongoDbIndexesExist() {
        // Ensure at least one document exists to trigger index creation
        clickEventRepository.save(ClickEvent.builder()
                .shortCode("idx-test").linkId(80L)
                .timestamp(Instant.now()).deviceType("DESKTOP").build());

        List<IndexInfo> indexes = mongoTemplate.indexOps("click_events").getIndexInfo();

        // Expected indexes: _id (default), shortCode, timestamp (TTL), linkId+timestamp compound
        assertThat(indexes.size()).isGreaterThanOrEqualTo(3);

        // Verify TTL index exists on timestamp
        boolean hasTtlIndex = indexes.stream()
                .anyMatch(idx -> idx.getExpireAfter().isPresent()
                        && idx.getExpireAfter().get().getSeconds() == 7776000);
        assertThat(hasTtlIndex).as("TTL index on timestamp (90 days) should exist").isTrue();

        // Verify shortCode index exists
        boolean hasShortCodeIndex = indexes.stream()
                .anyMatch(idx -> idx.getIndexFields().stream()
                        .anyMatch(f -> f.getKey().equals("shortCode")));
        assertThat(hasShortCodeIndex).as("Index on shortCode should exist").isTrue();
    }

    // ────────────────────────────────────────────────────────────────
    //  Bulk Insert Performance Smoke Test
    // ────────────────────────────────────────────────────────────────

    @Test
    void testBulkInsertPerformance() {
        Instant start = Instant.now();

        for (int i = 0; i < 100; i++) {
            clickEventRepository.save(ClickEvent.builder()
                    .shortCode("bulk-" + (i % 10))
                    .linkId((long) (i % 10))
                    .timestamp(Instant.now())
                    .deviceType(i % 2 == 0 ? "DESKTOP" : "MOBILE")
                    .browser("Chrome")
                    .operatingSystem("Windows 10/11")
                    .build());
        }

        Instant end = Instant.now();
        long durationMs = ChronoUnit.MILLIS.between(start, end);

        assertThat(clickEventRepository.count()).isEqualTo(100L);
        // 100 inserts should complete in under 10 seconds even on slow machines
        assertThat(durationMs).isLessThan(10_000L);
    }
}
