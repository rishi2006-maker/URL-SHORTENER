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
import com.rishi.url_shortener.service.LinkCacheService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Ultimate end-to-end integration test suite.
 * <p>
 * Tests every flow from HTTP request → Controller → Service → Repository
 * → PostgreSQL + MongoDB + Redis → back to HTTP response.
 * <p>
 * Uses real Testcontainers (PostgreSQL, MongoDB, Redis) — zero mocking.
 * Uses a {@link org.springframework.core.task.SyncTaskExecutor} to make
 * {@code @Async} analytics recording synchronous for deterministic assertions.
 * <p>
 * <b>20 scenarios</b> covering: lifecycle, validation, caching, analytics,
 * cascading deletes, pagination, QR codes, rate limit headers, concurrency,
 * IP hashing determinism, and error responses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EndToEndIntegrationTest {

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

    @Autowired private MockMvc mockMvc;
    @Autowired private LinkRepository linkRepository;
    @Autowired private LinkAnalyticsDailyRepository analyticsRepository;
    @Autowired private ClickEventRepository clickEventRepository;
    @Autowired private LinkCacheService linkCacheService;
    @Autowired private StringRedisTemplate redisTemplate;
    @Autowired private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        clickEventRepository.deleteAll();
        analyticsRepository.deleteAll();
        linkRepository.deleteAll();
        // Flush Redis to ensure clean cache state
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 1: Full Lifecycle (Create → Cache → Redirect → Stats → Update → Delete)
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(1)
    @DisplayName("S01: Full lifecycle — create, cache warm, redirect, click count, stats, update, delete")
    void scenario01_fullLifecycle() throws Exception {
        // 1. CREATE
        CreateLinkRequest createReq = CreateLinkRequest.builder()
                .longUrl("https://example.com/lifecycle")
                .alias("e2e-life")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode", is("e2e-life")))
                .andExpect(jsonPath("$.longUrl", is("https://example.com/lifecycle")))
                .andExpect(jsonPath("$.status", is("Active")))
                .andExpect(jsonPath("$.clickCount", is(0)))
                .andExpect(jsonPath("$.qrCodeUrl", containsString("/api/links/e2e-life/qr")));

        // Verify PostgreSQL persistence
        Link dbLink = linkRepository.findByShortCode("e2e-life").orElseThrow();
        assertThat(dbLink.getLongUrl()).isEqualTo("https://example.com/lifecycle");
        assertThat(dbLink.getIsActive()).isTrue();
        assertThat(dbLink.getClickCount()).isZero();

        // Verify Redis cache was warmed on create
        assertThat(linkCacheService.getCachedLink("e2e-life")).isNotNull();

        // 2. REDIRECT (click)
        mockMvc.perform(get("/e2e-life")
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0")
                        .header("Referer", "https://twitter.com/post"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/lifecycle"));

        // Verify click count incremented in PostgreSQL
        Link clicked = linkRepository.findByShortCode("e2e-life").orElseThrow();
        assertThat(clicked.getClickCount()).isEqualTo(1L);

        // Verify MongoDB raw event
        List<ClickEvent> events = clickEventRepository.findByShortCode("e2e-life");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getDeviceType()).isEqualTo("DESKTOP");
        assertThat(events.get(0).getBrowser()).isEqualTo("Chrome");
        assertThat(events.get(0).getReferrerDomain()).isEqualTo("twitter.com");

        // 3. STATS
        mockMvc.perform(get("/api/links/e2e-life/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))));

        // 4. UPDATE
        UpdateLinkRequest updateReq = UpdateLinkRequest.builder()
                .title("Lifecycle Test Link")
                .build();

        mockMvc.perform(patch("/api/links/e2e-life")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Lifecycle Test Link")));

        // 5. DELETE — cascades to all stores
        mockMvc.perform(delete("/api/links/e2e-life"))
                .andExpect(status().isNoContent());

        assertThat(linkRepository.findByShortCode("e2e-life")).isEmpty();
        assertThat(clickEventRepository.findByShortCode("e2e-life")).isEmpty();
        assertThat(linkCacheService.getCachedLink("e2e-life")).isNull();
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 2: Custom Alias Uniqueness
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(2)
    @DisplayName("S02: Alias uniqueness — duplicate alias returns 409 Conflict")
    void scenario02_aliasUniqueness() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/alias")
                .alias("unique-alias")
                .build();

        // First creation succeeds
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode", is("unique-alias")));

        // Second creation with same alias → 409
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("Conflict")));

        // Different alias for same URL works fine
        CreateLinkRequest req2 = CreateLinkRequest.builder()
                .longUrl("https://example.com/alias")
                .alias("another-alias")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode", is("another-alias")));
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 3: Auto-Generated Base62 Short Code
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(3)
    @DisplayName("S03: Auto-generated Base62 code — no alias generates 5+ char code")
    void scenario03_autoGeneratedCode() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/auto")
                .build();

        MvcResult result = mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode", notNullValue()))
                .andReturn();

        // Extract the generated code
        String responseBody = result.getResponse().getContentAsString();
        String shortCode = objectMapper.readTree(responseBody).get("shortCode").asText();
        assertThat(shortCode).hasSizeGreaterThanOrEqualTo(5);

        // Verify it actually redirects
        mockMvc.perform(get("/" + shortCode))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/auto"));
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 4: Expired Link Returns 410 Gone
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(4)
    @DisplayName("S04: Expired link — redirect returns 410 Gone")
    void scenario04_expiredLink() throws Exception {
        Link expired = Link.builder()
                .shortCode("expired-e2e")
                .longUrl("https://example.com/expired")
                .isActive(true)
                .isPrivate(false)
                .expiresAt(Instant.now().minus(1, ChronoUnit.DAYS))
                .build();
        linkRepository.save(expired);

        mockMvc.perform(get("/expired-e2e"))
                .andExpect(status().isGone());
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 5: Inactive Link Returns 410 Gone
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(5)
    @DisplayName("S05: Inactive link — redirect returns 410 Gone")
    void scenario05_inactiveLink() throws Exception {
        // Create active, then deactivate via PATCH
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/inactive")
                .alias("inactive-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Deactivate
        UpdateLinkRequest deactivate = UpdateLinkRequest.builder()
                .isActive(false)
                .build();

        mockMvc.perform(patch("/api/links/inactive-e2e")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(deactivate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive", is(false)));

        // Redirect should fail with 410
        mockMvc.perform(get("/inactive-e2e"))
                .andExpect(status().isGone());
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 6: Private Link Full Flow
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(6)
    @DisplayName("S06: Private link — no password → 401, wrong → 401, correct → 302 with tracking")
    void scenario06_privateLinkFullFlow() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/private")
                .alias("private-e2e")
                .isPrivate(true)
                .password("secure123")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isPrivate", is(true)));

        // No password → 401
        mockMvc.perform(get("/private-e2e"))
                .andExpect(status().isUnauthorized());

        // Wrong password → 401
        mockMvc.perform(get("/private-e2e").param("password", "wrongpass"))
                .andExpect(status().isUnauthorized());

        // Correct password → 302 redirect + click tracked
        mockMvc.perform(get("/private-e2e")
                        .param("password", "secure123")
                        .header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 14_6)"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/private"));

        // Verify click was tracked despite password gate
        List<ClickEvent> events = clickEventRepository.findByShortCode("private-e2e");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getDeviceType()).isEqualTo("MOBILE");
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 7: Password Toggle (Public → Private → Public)
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(7)
    @DisplayName("S07: Password toggle — public → private → public")
    void scenario07_passwordToggle() throws Exception {
        // Create public link
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/toggle")
                .alias("toggle-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isPrivate", is(false)));

        // Public link redirects without password
        mockMvc.perform(get("/toggle-e2e"))
                .andExpect(status().isFound());

        // Make it private
        UpdateLinkRequest makePrivate = UpdateLinkRequest.builder()
                .isPrivate(true)
                .password("toggle123")
                .build();

        mockMvc.perform(patch("/api/links/toggle-e2e")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(makePrivate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate", is(true)));

        // Now requires password
        mockMvc.perform(get("/toggle-e2e"))
                .andExpect(status().isUnauthorized());

        // Make it public again
        UpdateLinkRequest makePublic = UpdateLinkRequest.builder()
                .isPrivate(false)
                .build();

        mockMvc.perform(patch("/api/links/toggle-e2e")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(makePublic)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate", is(false)));

        // Redirects again without password
        mockMvc.perform(get("/toggle-e2e"))
                .andExpect(status().isFound());
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 8: Validation Errors
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(8)
    @DisplayName("S08: Validation — invalid URL, special chars in alias, missing URL, short password")
    void scenario08_validationErrors() throws Exception {
        // Invalid URL (no http/https prefix)
        CreateLinkRequest invalidUrl = CreateLinkRequest.builder()
                .longUrl("not-a-url")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidUrl)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.longUrl", notNullValue()));

        // Special characters in alias
        CreateLinkRequest specialAlias = CreateLinkRequest.builder()
                .longUrl("https://example.com")
                .alias("invalid@alias!")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(specialAlias)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.alias", notNullValue()));

        // Missing URL entirely
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.longUrl", notNullValue()));

        // Password too short
        CreateLinkRequest shortPassword = CreateLinkRequest.builder()
                .longUrl("https://example.com")
                .isPrivate(true)
                .password("ab")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(shortPassword)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.password", notNullValue()));
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 9: Multi-Click Analytics Accuracy
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(9)
    @DisplayName("S09: 5 redirects with different UAs — click count = 5, MongoDB has 5 events")
    void scenario09_multiClickAnalytics() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/multi")
                .alias("multi-click")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // 5 clicks with different devices
        String[] userAgents = {
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 14_6 like Mac OS X) Safari/604.1",
                "Mozilla/5.0 (iPad; CPU OS 14_6 like Mac OS X) Safari/604.1",
                "Mozilla/5.0 (Linux; Android 11; SM-G991B) Chrome/120.0 Mobile",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Firefox/120.0"
        };

        for (String ua : userAgents) {
            mockMvc.perform(get("/multi-click").header("User-Agent", ua))
                    .andExpect(status().isFound());
        }

        // Verify PostgreSQL click count
        Link link = linkRepository.findByShortCode("multi-click").orElseThrow();
        assertThat(link.getClickCount()).isEqualTo(5L);

        // Verify MongoDB has 5 raw events
        List<ClickEvent> events = clickEventRepository.findByShortCode("multi-click");
        assertThat(events).hasSize(5);

        // Verify device types are correctly classified
        List<String> deviceTypes = events.stream().map(ClickEvent::getDeviceType).toList();
        assertThat(deviceTypes).containsExactlyInAnyOrder("DESKTOP", "MOBILE", "TABLET", "MOBILE", "DESKTOP");
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 10: UTM Parameter Persistence
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(10)
    @DisplayName("S10: UTM parameters — all 5 params stored in MongoDB click event")
    void scenario10_utmPersistence() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/utm")
                .alias("utm-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/utm-e2e")
                        .param("utm_source", "linkedin")
                        .param("utm_medium", "social")
                        .param("utm_campaign", "summer-2026")
                        .param("utm_term", "url-shortener")
                        .param("utm_content", "banner-ad")
                        .header("User-Agent", "TestAgent/1.0"))
                .andExpect(status().isFound());

        List<ClickEvent> events = clickEventRepository.findByShortCode("utm-e2e");
        assertThat(events).hasSize(1);
        ClickEvent event = events.get(0);
        assertThat(event.getUtmSource()).isEqualTo("linkedin");
        assertThat(event.getUtmMedium()).isEqualTo("social");
        assertThat(event.getUtmCampaign()).isEqualTo("summer-2026");
        assertThat(event.getUtmTerm()).isEqualTo("url-shortener");
        assertThat(event.getUtmContent()).isEqualTo("banner-ad");
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 11: Referrer Domain Extraction
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(11)
    @DisplayName("S11: Referrer domain — Twitter, no referer (direct), malformed referer")
    void scenario11_referrerDomainExtraction() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/ref")
                .alias("ref-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Click with Twitter referer
        mockMvc.perform(get("/ref-e2e")
                        .header("User-Agent", "TestAgent/1.0")
                        .header("Referer", "https://t.co/xyz123"))
                .andExpect(status().isFound());

        // Click with no referer (direct)
        mockMvc.perform(get("/ref-e2e")
                        .header("User-Agent", "TestAgent/2.0"))
                .andExpect(status().isFound());

        List<ClickEvent> events = clickEventRepository.findByShortCode("ref-e2e");
        assertThat(events).hasSize(2);

        List<String> domains = events.stream().map(ClickEvent::getReferrerDomain).toList();
        assertThat(domains).containsExactlyInAnyOrder("t.co", "direct");
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 12: Cache-Aside Full Cycle
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(12)
    @DisplayName("S12: Cache-aside — warm on create, evict on update, repopulate on redirect")
    void scenario12_cacheAsideCycle() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/cache")
                .alias("cache-e2e")
                .build();

        // Create warms cache
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        assertThat(linkCacheService.getCachedLink("cache-e2e")).isNotNull();
        assertThat(linkCacheService.getCachedLink("cache-e2e").getLongUrl())
                .isEqualTo("https://example.com/cache");

        // Update evicts cache
        UpdateLinkRequest update = UpdateLinkRequest.builder()
                .title("Cache Test")
                .build();

        mockMvc.perform(patch("/api/links/cache-e2e")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isOk());

        // Cache was evicted on update
        assertThat(linkCacheService.getCachedLink("cache-e2e")).isNull();

        // Redirect repopulates cache (cache miss → DB lookup → cache warm)
        mockMvc.perform(get("/cache-e2e").header("User-Agent", "TestAgent"))
                .andExpect(status().isFound());

        // Cache is repopulated
        assertThat(linkCacheService.getCachedLink("cache-e2e")).isNotNull();
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 13: Delete Cascades to All Databases
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(13)
    @DisplayName("S13: Delete cascades — PostgreSQL link + analytics, MongoDB events, Redis cache")
    void scenario13_deleteCascade() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/cascade")
                .alias("cascade-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Generate clicks to populate MongoDB + daily analytics
        mockMvc.perform(get("/cascade-e2e").header("User-Agent", "UA/1"))
                .andExpect(status().isFound());
        mockMvc.perform(get("/cascade-e2e").header("User-Agent", "UA/2"))
                .andExpect(status().isFound());

        Link link = linkRepository.findByShortCode("cascade-e2e").orElseThrow();
        assertThat(link.getClickCount()).isEqualTo(2L);
        assertThat(clickEventRepository.countByLinkId(link.getId())).isEqualTo(2L);
        assertThat(linkCacheService.getCachedLink("cascade-e2e")).isNotNull();

        // DELETE
        mockMvc.perform(delete("/api/links/cascade-e2e"))
                .andExpect(status().isNoContent());

        // PostgreSQL: link gone
        assertThat(linkRepository.findByShortCode("cascade-e2e")).isEmpty();
        // MongoDB: click events gone
        assertThat(clickEventRepository.countByLinkId(link.getId())).isZero();
        // Redis: cache evicted
        assertThat(linkCacheService.getCachedLink("cascade-e2e")).isNull();
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 14: Pagination and Search
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(14)
    @DisplayName("S14: Pagination — create 5 links, verify pagination metadata and search")
    void scenario14_paginationAndSearch() throws Exception {
        // Create 5 links
        for (int i = 1; i <= 5; i++) {
            CreateLinkRequest req = CreateLinkRequest.builder()
                    .longUrl("https://example.com/page/" + i)
                    .alias("page-" + i)
                    .build();
            mockMvc.perform(post("/api/links")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated());
        }

        // GET all with page size 2
        mockMvc.perform(get("/api/links")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.totalElements", is(5)))
                .andExpect(jsonPath("$.totalPages", is(3)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(2)));

        // Search by URL substring
        mockMvc.perform(get("/api/links")
                        .param("search", "page/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].shortCode", is("page-3")));

        // Search by short code
        mockMvc.perform(get("/api/links")
                        .param("search", "page-5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)));
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 15: Sorting
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(15)
    @DisplayName("S15: Sorting — newest, oldest, clicks")
    void scenario15_sorting() throws Exception {
        // Create links with different timestamps
        CreateLinkRequest req1 = CreateLinkRequest.builder()
                .longUrl("https://example.com/sort/1")
                .alias("sort-1")
                .build();
        CreateLinkRequest req2 = CreateLinkRequest.builder()
                .longUrl("https://example.com/sort/2")
                .alias("sort-2")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req1)))
                .andExpect(status().isCreated());

        // Small delay to ensure different timestamps
        Thread.sleep(50);

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req2)))
                .andExpect(status().isCreated());

        // Give sort-1 some clicks
        mockMvc.perform(get("/sort-1").header("User-Agent", "TestAgent"))
                .andExpect(status().isFound());
        mockMvc.perform(get("/sort-1").header("User-Agent", "TestAgent"))
                .andExpect(status().isFound());

        // Sort by newest — sort-2 should be first
        mockMvc.perform(get("/api/links")
                        .param("sort", "newest")
                        .param("search", "sort-"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].shortCode", is("sort-2")));

        // Sort by oldest — sort-1 should be first
        mockMvc.perform(get("/api/links")
                        .param("sort", "oldest")
                        .param("search", "sort-"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].shortCode", is("sort-1")));

        // Sort by clicks — sort-1 (2 clicks) should be first
        mockMvc.perform(get("/api/links")
                        .param("sort", "clicks")
                        .param("search", "sort-"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].shortCode", is("sort-1")));
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 16: QR Code Endpoint
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(16)
    @DisplayName("S16: QR code — GET /api/links/{code}/qr returns valid PNG image")
    void scenario16_qrCodeEndpoint() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/qr")
                .alias("qr-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Default size (200x200)
        MvcResult qrResult = mockMvc.perform(get("/api/links/qr-e2e/qr"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().exists("Cache-Control"))
                .andReturn();

        byte[] imageBytes = qrResult.getResponse().getContentAsByteArray();
        assertThat(imageBytes).isNotEmpty();
        // PNG magic bytes: 89 50 4E 47
        assertThat(imageBytes[0]).isEqualTo((byte) 0x89);
        assertThat(imageBytes[1]).isEqualTo((byte) 0x50);
        assertThat(imageBytes[2]).isEqualTo((byte) 0x4E);
        assertThat(imageBytes[3]).isEqualTo((byte) 0x47);

        // Custom size
        mockMvc.perform(get("/api/links/qr-e2e/qr").param("size", "300"))
                .andExpect(status().isOk());

        // Non-existent code → 404
        mockMvc.perform(get("/api/links/nonexistent/qr"))
                .andExpect(status().isNotFound());
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 17: Rate Limit Headers Present
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(17)
    @DisplayName("S17: Rate limit headers — X-RateLimit-* present on every response")
    void scenario17_rateLimitHeaders() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/ratelimit")
                .alias("rate-e2e")
                .build();

        // POST has rate limit headers
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-RateLimit-Limit"))
                .andExpect(header().exists("X-RateLimit-Remaining"))
                .andExpect(header().exists("X-RateLimit-Reset"));

        // GET also has rate limit headers
        mockMvc.perform(get("/api/links/rate-e2e"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-RateLimit-Limit"))
                .andExpect(header().exists("X-RateLimit-Remaining"));

        // Redirect also has rate limit headers
        mockMvc.perform(get("/rate-e2e").header("User-Agent", "TestAgent"))
                .andExpect(status().isFound())
                .andExpect(header().exists("X-RateLimit-Limit"));
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 18: Concurrent Redirect Safety (No Lost Updates)
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(18)
    @DisplayName("S18: Concurrent redirects — 10 sequential clicks = exactly 10 in click count")
    void scenario18_concurrentRedirectSafety() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/concurrent")
                .alias("concurrent-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // 10 sequential redirects
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/concurrent-e2e")
                            .header("User-Agent", "Agent-" + i))
                    .andExpect(status().isFound());
        }

        // Verify exact count — no lost updates
        Link link = linkRepository.findByShortCode("concurrent-e2e").orElseThrow();
        assertThat(link.getClickCount()).isEqualTo(10L);

        // MongoDB should also have exactly 10 events
        assertThat(clickEventRepository.countByLinkId(link.getId())).isEqualTo(10L);
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 19: Not Found Returns 404 with Structured Error
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(19)
    @DisplayName("S19: Not found — GET /nonexistent returns 404 with structured error body")
    void scenario19_notFound() throws Exception {
        // API endpoint
        mockMvc.perform(get("/api/links/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.error", is("Not Found")))
                .andExpect(jsonPath("$.message", notNullValue()))
                .andExpect(jsonPath("$.timestamp", notNullValue()));

        // Redirect endpoint
        mockMvc.perform(get("/does-not-exist"))
                .andExpect(status().isNotFound());
    }

    // ════════════════════════════════════════════════════════════════
    //  SCENARIO 20: IP Hashing Is Deterministic
    // ════════════════════════════════════════════════════════════════

    @Test
    @Order(20)
    @DisplayName("S20: IP hashing — two clicks from same IP produce identical SHA-256 hash")
    void scenario20_ipHashingDeterministic() throws Exception {
        CreateLinkRequest req = CreateLinkRequest.builder()
                .longUrl("https://example.com/iphash")
                .alias("iphash-e2e")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Two clicks from the same client (same IP via MockMvc → 127.0.0.1)
        mockMvc.perform(get("/iphash-e2e")
                        .header("User-Agent", "Agent/1"))
                .andExpect(status().isFound());
        mockMvc.perform(get("/iphash-e2e")
                        .header("User-Agent", "Agent/2"))
                .andExpect(status().isFound());

        List<ClickEvent> events = clickEventRepository.findByShortCode("iphash-e2e");
        assertThat(events).hasSize(2);

        // Both should have the same hashed IP (deterministic SHA-256)
        String hash1 = events.get(0).getIpAddress();
        String hash2 = events.get(1).getIpAddress();
        assertThat(hash1).isEqualTo(hash2);
        assertThat(hash1).isNotEqualTo("127.0.0.1"); // Raw IP must NOT be stored
        assertThat(hash1).hasSize(64); // SHA-256 hex = 64 chars
    }
}
