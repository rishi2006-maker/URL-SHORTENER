package com.rishi.url_shortener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rishi.url_shortener.config.TestcontainersConfig;
import com.rishi.url_shortener.dto.CreateLinkRequest;
import com.rishi.url_shortener.dto.UpdateLinkRequest;
import com.rishi.url_shortener.entity.ClickEvent;
import com.rishi.url_shortener.entity.Link;
import com.rishi.url_shortener.repository.ClickEventRepository;
import com.rishi.url_shortener.repository.LinkAnalyticsDailyRepository;
import com.rishi.url_shortener.repository.LinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Full end-to-end integration tests using real PostgreSQL and MongoDB
 * containers via Testcontainers. No mocking — tests the complete
 * request lifecycle from HTTP to database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
public class IntegrationTest {

    /**
     * Forces @Async methods to execute synchronously in the test thread,
     * so assertions can verify database state immediately after the request.
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class AsyncConfig {
        @org.springframework.context.annotation.Bean(name = "taskExecutor")
        public org.springframework.core.task.TaskExecutor taskExecutor() {
            return new org.springframework.core.task.SyncTaskExecutor();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LinkRepository linkRepository;

    @Autowired
    private LinkAnalyticsDailyRepository analyticsRepository;

    @Autowired
    private ClickEventRepository clickEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        clickEventRepository.deleteAll();    // Clean MongoDB
        analyticsRepository.deleteAll();     // Clean dependent Postgres table first
        linkRepository.deleteAll();          // Clean Postgres links table
    }

    // ────────────────────────────────────────────────────────────────
    //  Link Creation Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testCreateShortLink() throws Exception {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.longUrl", is("https://example.com")))
                .andExpect(jsonPath("$.shortCode", notNullValue()))
                .andExpect(jsonPath("$.qrCodeUrl", notNullValue()))
                .andExpect(jsonPath("$.status", is("Active")));
    }

    @Test
    void testCreateShortLinkWithAlias() throws Exception {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com")
                .alias("my-alias")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode", is("my-alias")));

        // Try creating with same alias again — should conflict
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("Conflict")));
    }

    @Test
    void testInvalidUrl() throws Exception {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("invalid-url")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.longUrl", notNullValue()));
    }

    // ────────────────────────────────────────────────────────────────
    //  Redirect & Click Tracking Tests (Postgres + MongoDB)
    // ────────────────────────────────────────────────────────────────

    @Test
    void testRedirectAndClickTracking() throws Exception {
        // Create link
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com")
                .alias("track-me")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Redirect
        mockMvc.perform(get("/track-me")
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0")
                        .header("Referer", "https://twitter.com/post"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com"));

        // Verify Postgres click count
        mockMvc.perform(get("/api/links/track-me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clickCount", is(1)));

        // Verify MongoDB raw click event was saved
        List<ClickEvent> events = clickEventRepository.findByShortCode("track-me");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getDeviceType()).isEqualTo("DESKTOP");
        assertThat(events.get(0).getBrowser()).isEqualTo("Chrome");
        assertThat(events.get(0).getOperatingSystem()).isEqualTo("Windows 10/11");
        assertThat(events.get(0).getReferrerDomain()).isEqualTo("twitter.com");
        assertThat(events.get(0).getIpAddress()).isNotEqualTo("hashed-ip"); // Real SHA-256 hash
        assertThat(events.get(0).getIpAddress()).isNotBlank();
    }

    @Test
    void testRedirectWithUtmParameters() throws Exception {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com/product")
                .alias("utm-test")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Redirect with UTM parameters in the query string
        mockMvc.perform(get("/utm-test")
                        .param("utm_source", "twitter")
                        .param("utm_medium", "social")
                        .param("utm_campaign", "launch-2026")
                        .param("utm_term", "url-shortener")
                        .param("utm_content", "ad-banner")
                        .header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 14_6 like Mac OS X)"))
                .andExpect(status().isFound());

        // Verify UTM parameters stored in MongoDB
        List<ClickEvent> events = clickEventRepository.findByShortCode("utm-test");
        assertThat(events).hasSize(1);
        ClickEvent event = events.get(0);
        assertThat(event.getUtmSource()).isEqualTo("twitter");
        assertThat(event.getUtmMedium()).isEqualTo("social");
        assertThat(event.getUtmCampaign()).isEqualTo("launch-2026");
        assertThat(event.getUtmTerm()).isEqualTo("url-shortener");
        assertThat(event.getUtmContent()).isEqualTo("ad-banner");
        assertThat(event.getDeviceType()).isEqualTo("MOBILE");
    }

    // ────────────────────────────────────────────────────────────────
    //  Full End-to-End Lifecycle (Create → Click → Update → Delete)
    // ────────────────────────────────────────────────────────────────

    @Test
    void testApiToDatabaseEndToEndLifecycle() throws Exception {
        // 1. Create
        CreateLinkRequest createRequest = CreateLinkRequest.builder()
                .longUrl("https://example.com/e2e")
                .alias("db-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode", is("db-e2e")));

        Link created = linkRepository.findByShortCode("db-e2e").orElseThrow();
        assertThat(created.getLongUrl()).isEqualTo("https://example.com/e2e");
        assertThat(created.getIsActive()).isTrue();
        assertThat(created.getClickCount()).isZero();

        // 2. Redirect (click)
        mockMvc.perform(get("/db-e2e")
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                        .header("Referer", "https://docs.example.com/source"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/e2e"));

        Link clicked = linkRepository.findByShortCode("db-e2e").orElseThrow();
        assertThat(clicked.getClickCount()).isEqualTo(1L);

        // Verify MongoDB click event
        assertThat(clickEventRepository.countByLinkId(created.getId())).isEqualTo(1L);

        // 3. Update
        UpdateLinkRequest updateRequest = UpdateLinkRequest.builder()
                .title("Database lifecycle")
                .isActive(false)
                .build();

        mockMvc.perform(patch("/api/links/db-e2e")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Database lifecycle")))
                .andExpect(jsonPath("$.isActive", is(false)));

        Link updated = linkRepository.findByShortCode("db-e2e").orElseThrow();
        assertThat(updated.getTitle()).isEqualTo("Database lifecycle");
        assertThat(updated.getIsActive()).isFalse();

        // 4. Delete — should cascade to both Postgres analytics and MongoDB events
        mockMvc.perform(delete("/api/links/db-e2e"))
                .andExpect(status().isNoContent());

        assertThat(linkRepository.findByShortCode("db-e2e")).isEmpty();
        assertThat(clickEventRepository.countByLinkId(created.getId())).isZero();
    }

    // ────────────────────────────────────────────────────────────────
    //  Link State Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testExpiredLink() throws Exception {
        Link link = Link.builder()
                .shortCode("expired")
                .longUrl("https://example.com")
                .isActive(true)
                .expiresAt(Instant.now().minus(1, ChronoUnit.DAYS))
                .isPrivate(false)
                .build();
        linkRepository.save(link);

        mockMvc.perform(get("/expired"))
                .andExpect(status().isGone());
    }

    @Test
    void testInactiveLink() throws Exception {
        Link link = Link.builder()
                .shortCode("inactive")
                .longUrl("https://example.com")
                .isActive(false)
                .isPrivate(false)
                .build();
        linkRepository.save(link);

        mockMvc.perform(get("/inactive"))
                .andExpect(status().isGone());
    }

    // ────────────────────────────────────────────────────────────────
    //  CRUD Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testUpdateLink() throws Exception {
        Link link = Link.builder()
                .shortCode("to-update")
                .longUrl("https://example.com")
                .isActive(true)
                .isPrivate(false)
                .build();
        linkRepository.save(link);

        UpdateLinkRequest request = UpdateLinkRequest.builder()
                .title("New Title")
                .isActive(false)
                .build();

        mockMvc.perform(patch("/api/links/to-update")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("New Title")))
                .andExpect(jsonPath("$.isActive", is(false)));
    }

    @Test
    void testDeleteLink() throws Exception {
        Link link = Link.builder()
                .shortCode("to-delete")
                .longUrl("https://example.com")
                .isActive(true)
                .isPrivate(false)
                .build();
        linkRepository.save(link);

        mockMvc.perform(delete("/api/links/to-delete"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/links/to-delete"))
                .andExpect(status().isNotFound());
    }

    // ────────────────────────────────────────────────────────────────
    //  Private Link Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testPrivateLink() throws Exception {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com")
                .alias("private-link")
                .isPrivate(true)
                .password("secret123")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isPrivate", is(true)));

        // No password → 401
        mockMvc.perform(get("/private-link"))
                .andExpect(status().isUnauthorized());

        // Wrong password → 401
        mockMvc.perform(get("/private-link").param("password", "wrong"))
                .andExpect(status().isUnauthorized());

        // Correct password → 302 redirect
        mockMvc.perform(get("/private-link").param("password", "secret123"))
                .andExpect(status().isFound());
    }

    // ────────────────────────────────────────────────────────────────
    //  Analytics Stats Endpoint Tests (Postgres daily aggregates)
    // ────────────────────────────────────────────────────────────────

    @Test
    void testAnalyticsRecordingAndStatsEndpoint() throws Exception {
        Link link = Link.builder()
                .shortCode("stats-test")
                .longUrl("https://example.com/stats")
                .isActive(true)
                .isPrivate(false)
                .build();
        linkRepository.save(link);

        // Mobile click from Twitter
        mockMvc.perform(get("/stats-test")
                        .header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 14_6 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1")
                        .header("Referer", "https://t.co/xyz123"))
                .andExpect(status().isFound());

        // Desktop click with no referer (direct)
        mockMvc.perform(get("/stats-test")
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0"))
                .andExpect(status().isFound());

        // Verify Postgres aggregated stats
        mockMvc.perform(get("/api/links/stats-test/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].deviceType", org.hamcrest.Matchers.anyOf(is("MOBILE"), is("DESKTOP"))))
                .andExpect(jsonPath("$[0].clickCount", is(1)))
                .andExpect(jsonPath("$[1].deviceType", org.hamcrest.Matchers.anyOf(is("MOBILE"), is("DESKTOP"))))
                .andExpect(jsonPath("$[1].clickCount", is(1)));

        // Verify MongoDB has both raw events
        List<ClickEvent> events = clickEventRepository.findByLinkIdOrderByTimestampDesc(link.getId());
        assertThat(events).hasSize(2);
    }

    // ────────────────────────────────────────────────────────────────
    //  Delete Cascade to MongoDB Test
    // ────────────────────────────────────────────────────────────────

    @Test
    void testDeleteLinkCascadesToMongoDB() throws Exception {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com/cascade")
                .alias("cascade-test")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Click twice to generate MongoDB events
        mockMvc.perform(get("/cascade-test")
                        .header("User-Agent", "TestAgent/1.0"))
                .andExpect(status().isFound());
        mockMvc.perform(get("/cascade-test")
                        .header("User-Agent", "TestAgent/2.0"))
                .andExpect(status().isFound());

        Link link = linkRepository.findByShortCode("cascade-test").orElseThrow();
        assertThat(clickEventRepository.countByLinkId(link.getId())).isEqualTo(2L);

        // Delete the link
        mockMvc.perform(delete("/api/links/cascade-test"))
                .andExpect(status().isNoContent());

        // Verify MongoDB events are cleaned up
        assertThat(clickEventRepository.countByLinkId(link.getId())).isZero();
    }
}
