package com.rishi.url_shortener.service;

import com.rishi.url_shortener.dto.LinkStatsResponse;
import com.rishi.url_shortener.entity.ClickEvent;
import com.rishi.url_shortener.entity.Link;
import com.rishi.url_shortener.entity.LinkAnalyticsDaily;
import com.rishi.url_shortener.exception.LinkNotFoundException;
import com.rishi.url_shortener.repository.ClickEventRepository;
import com.rishi.url_shortener.repository.LinkAnalyticsDailyRepository;
import com.rishi.url_shortener.repository.LinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class AnalyticsServiceTest {

    @Mock
    private LinkAnalyticsDailyRepository analyticsRepository;

    @Mock
    private LinkRepository linkRepository;

    @Mock
    private ClickEventRepository clickEventRepository;

    @Mock
    private GeoIpService geoIpService;

    @InjectMocks
    private AnalyticsService analyticsService;

    private Link link;

    @BeforeEach
    void setUp() {
        link = Link.builder()
                .id(1L)
                .shortCode("test")
                .longUrl("https://example.com")
                .build();
        lenient().when(geoIpService.resolveCountryCode(anyString())).thenReturn("US");
        lenient().when(geoIpService.resolveCountryCode(isNull())).thenReturn("US");
    }

    // ────────────────────────────────────────────────────────────────
    //  recordClickAsync Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testRecordClickAsync_MobileFromTwitter() {
        when(linkRepository.findById(1L)).thenReturn(Optional.of(link));

        Map<String, String> utmParams = Map.of(
                "utm_source", "twitter",
                "utm_medium", "social",
                "utm_campaign", "launch-2026"
        );

        analyticsService.recordClickAsync(
                1L,
                "Mozilla/5.0 (iPhone; CPU iPhone OS 14_6 like Mac OS X)",
                "https://twitter.com/path",
                "192.168.1.100",
                utmParams
        );

        // Verify MongoDB save with full field population
        ArgumentCaptor<ClickEvent> clickEventCaptor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(clickEventRepository, times(1)).save(clickEventCaptor.capture());
        ClickEvent savedEvent = clickEventCaptor.getValue();

        assertThat(savedEvent.getShortCode()).isEqualTo("test");
        assertThat(savedEvent.getLinkId()).isEqualTo(1L);
        assertThat(savedEvent.getDeviceType()).isEqualTo("MOBILE");
        assertThat(savedEvent.getBrowser()).isNotNull();
        assertThat(savedEvent.getOperatingSystem()).isEqualTo("iOS");
        assertThat(savedEvent.getReferrerDomain()).isEqualTo("twitter.com");
        assertThat(savedEvent.getTimestamp()).isNotNull();
        assertThat(savedEvent.getUtmSource()).isEqualTo("twitter");
        assertThat(savedEvent.getUtmMedium()).isEqualTo("social");
        assertThat(savedEvent.getUtmCampaign()).isEqualTo("launch-2026");
        // IP should be SHA-256 hashed, not raw
        assertThat(savedEvent.getIpAddress()).isNotEqualTo("192.168.1.100");
        assertThat(savedEvent.getIpAddress()).isNotEqualTo("hashed-ip");
        assertThat(savedEvent.getIpAddress()).hasSize(64); // SHA-256 hex length

        // Verify PostgreSQL upsert
        verify(analyticsRepository, times(1)).upsertClickEvent(
                eq(1L),
                any(LocalDate.class),
                eq("US"),
                eq("MOBILE"),
                eq("twitter.com")
        );
    }

    @Test
    void testRecordClickAsync_DesktopDirect() {
        when(linkRepository.findById(1L)).thenReturn(Optional.of(link));

        analyticsService.recordClickAsync(
                1L,
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0",
                null,
                "10.0.0.1",
                null
        );

        ArgumentCaptor<ClickEvent> captor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(clickEventRepository).save(captor.capture());
        ClickEvent event = captor.getValue();

        assertThat(event.getDeviceType()).isEqualTo("DESKTOP");
        assertThat(event.getBrowser()).isEqualTo("Chrome");
        assertThat(event.getOperatingSystem()).isEqualTo("Windows 10/11");
        assertThat(event.getReferrerDomain()).isEqualTo("direct");
        assertThat(event.getUtmSource()).isNull();
        assertThat(event.getUtmMedium()).isNull();
    }

    @Test
    void testRecordClickAsync_InvalidLink() {
        when(linkRepository.findById(2L)).thenReturn(Optional.empty());

        analyticsService.recordClickAsync(
                2L,
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64)",
                "direct",
                "127.0.0.1",
                null
        );

        // Verify MongoDB save was NOT called
        verify(clickEventRepository, never()).save(any(ClickEvent.class));

        // Verify PostgreSQL upsert WAS called (fire-and-forget, doesn't check link existence)
        verify(analyticsRepository, times(1)).upsertClickEvent(
                eq(2L),
                any(LocalDate.class),
                eq("US"),
                eq("DESKTOP"),
                eq("direct")
        );
    }

    @Test
    void testRecordClickAsync_TabletDevice() {
        when(linkRepository.findById(1L)).thenReturn(Optional.of(link));

        analyticsService.recordClickAsync(
                1L,
                "Mozilla/5.0 (iPad; CPU OS 14_6 like Mac OS X) AppleWebKit/605.1.15",
                null,
                "10.0.0.1",
                null
        );

        ArgumentCaptor<ClickEvent> captor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(clickEventRepository).save(captor.capture());
        assertThat(captor.getValue().getDeviceType()).isEqualTo("TABLET");
        assertThat(captor.getValue().getOperatingSystem()).isEqualTo("iOS");
    }

    @Test
    void testRecordClickAsync_NullUserAgent() {
        when(linkRepository.findById(1L)).thenReturn(Optional.of(link));

        analyticsService.recordClickAsync(1L, null, null, null, null);

        ArgumentCaptor<ClickEvent> captor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(clickEventRepository).save(captor.capture());
        ClickEvent event = captor.getValue();

        assertThat(event.getDeviceType()).isEqualTo("UNKNOWN");
        assertThat(event.getBrowser()).isEqualTo("Unknown");
        assertThat(event.getOperatingSystem()).isEqualTo("Unknown");
        assertThat(event.getIpAddress()).isEqualTo("unknown");
    }

    // ────────────────────────────────────────────────────────────────
    //  Device Type Classification Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testDeviceTypeClassification() {
        assertThat(analyticsService.classifyDeviceType("Mozilla/5.0 (iPhone; CPU iPhone OS 14_6)")).isEqualTo("MOBILE");
        assertThat(analyticsService.classifyDeviceType("Mozilla/5.0 (iPad; CPU OS 14_6)")).isEqualTo("TABLET");
        assertThat(analyticsService.classifyDeviceType("Mozilla/5.0 (Linux; Android 11) Mobile")).isEqualTo("MOBILE");
        assertThat(analyticsService.classifyDeviceType("Mozilla/5.0 (Linux; Android 11) Tablet")).isEqualTo("TABLET");
        assertThat(analyticsService.classifyDeviceType("Mozilla/5.0 (Windows NT 10.0; Win64; x64)")).isEqualTo("DESKTOP");
        assertThat(analyticsService.classifyDeviceType("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")).isEqualTo("DESKTOP");
        assertThat(analyticsService.classifyDeviceType(null)).isEqualTo("UNKNOWN");
        assertThat(analyticsService.classifyDeviceType("")).isEqualTo("UNKNOWN");
    }

    // ────────────────────────────────────────────────────────────────
    //  Browser Extraction Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testBrowserExtraction() {
        assertThat(analyticsService.extractBrowser("Mozilla/5.0 Chrome/120.0 Safari/537.36")).isEqualTo("Chrome");
        assertThat(analyticsService.extractBrowser("Mozilla/5.0 Firefox/121.0")).isEqualTo("Firefox");
        assertThat(analyticsService.extractBrowser("Mozilla/5.0 (Macintosh) Safari/605.1.15")).isEqualTo("Safari");
        assertThat(analyticsService.extractBrowser("Mozilla/5.0 Edg/120.0")).isEqualTo("Edge");
        assertThat(analyticsService.extractBrowser("Mozilla/5.0 OPR/104.0")).isEqualTo("Opera");
        assertThat(analyticsService.extractBrowser(null)).isEqualTo("Unknown");
    }

    // ────────────────────────────────────────────────────────────────
    //  OS Extraction Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testOperatingSystemExtraction() {
        assertThat(analyticsService.extractOperatingSystem("Mozilla/5.0 (Windows NT 10.0; Win64; x64)")).isEqualTo("Windows 10/11");
        assertThat(analyticsService.extractOperatingSystem("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")).isEqualTo("macOS");
        assertThat(analyticsService.extractOperatingSystem("Mozilla/5.0 (iPhone; CPU iPhone OS 14_6)")).isEqualTo("iOS");
        assertThat(analyticsService.extractOperatingSystem("Mozilla/5.0 (Linux; Android 11)")).isEqualTo("Android");
        assertThat(analyticsService.extractOperatingSystem("Mozilla/5.0 (X11; Linux x86_64)")).isEqualTo("Linux");
        assertThat(analyticsService.extractOperatingSystem(null)).isEqualTo("Unknown");
    }

    // ────────────────────────────────────────────────────────────────
    //  IP Hashing Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testIpHashing() {
        String hash1 = analyticsService.hashIpAddress("192.168.1.100");
        String hash2 = analyticsService.hashIpAddress("192.168.1.100");
        String hash3 = analyticsService.hashIpAddress("10.0.0.1");

        // Deterministic: same IP → same hash
        assertThat(hash1).isEqualTo(hash2);
        // Different IP → different hash
        assertThat(hash1).isNotEqualTo(hash3);
        // SHA-256 produces 64 hex characters
        assertThat(hash1).hasSize(64);
        // Null/blank → "unknown"
        assertThat(analyticsService.hashIpAddress(null)).isEqualTo("unknown");
        assertThat(analyticsService.hashIpAddress("")).isEqualTo("unknown");
    }

    // ────────────────────────────────────────────────────────────────
    //  getStats Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void testGetStats_Success() {
        when(linkRepository.findByShortCode("test")).thenReturn(Optional.of(link));

        LinkAnalyticsDaily stat = LinkAnalyticsDaily.builder()
                .id(10L)
                .link(link)
                .date(LocalDate.now())
                .clickCount(5L)
                .deviceType("MOBILE")
                .referrerDomain("twitter.com")
                .countryCode("US")
                .build();

        when(analyticsRepository.findByLinkIdOrderByDateDesc(1L)).thenReturn(List.of(stat));

        List<LinkStatsResponse> stats = analyticsService.getStats("test");

        assertThat(stats).hasSize(1);
        assertThat(stats.get(0).getClickCount()).isEqualTo(5L);
        assertThat(stats.get(0).getDeviceType()).isEqualTo("MOBILE");
    }

    @Test
    void testGetStats_LinkNotFound() {
        when(linkRepository.findByShortCode("notfound")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> analyticsService.getStats("notfound"))
                .isInstanceOf(LinkNotFoundException.class);
    }
}
