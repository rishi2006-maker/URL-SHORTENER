package com.rishi.url_shortener.service;

import com.rishi.url_shortener.dto.CreateLinkRequest;
import com.rishi.url_shortener.dto.LinkResponse;
import com.rishi.url_shortener.entity.Link;
import com.rishi.url_shortener.exception.AliasAlreadyExistsException;
import com.rishi.url_shortener.exception.InvalidPasswordException;
import com.rishi.url_shortener.exception.LinkExpiredException;
import com.rishi.url_shortener.exception.LinkInactiveException;
import com.rishi.url_shortener.exception.PasswordRequiredException;
import com.rishi.url_shortener.repository.ClickEventRepository;
import com.rishi.url_shortener.repository.LinkAnalyticsDailyRepository;
import com.rishi.url_shortener.repository.LinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LinkServiceTest {

    private static final String BASE_URL = "http://localhost:8080";
    private static final long BASE_COUNTER_START = 100_000_000L;

    @Mock
    private LinkRepository linkRepository;

    @Mock
    private LinkAnalyticsDailyRepository analyticsRepository;

    @Mock
    private ClickEventRepository clickEventRepository;

    @Mock
    private ShortCodeGenerator shortCodeGenerator;

    @Mock
    private AnalyticsService analyticsService;

    @Mock
    private LinkCacheService linkCacheService;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private LinkService linkService;

    @BeforeEach
    void setUp() {
        linkService = new LinkService(
                linkRepository,
                analyticsRepository,
                clickEventRepository,
                shortCodeGenerator,
                passwordEncoder,
                analyticsService,
                linkCacheService
        );
        ReflectionTestUtils.setField(linkService, "baseUrl", BASE_URL);
        ReflectionTestUtils.setField(linkService, "baseCounterStart", BASE_COUNTER_START);
    }

    // ────────────────────────────────────────────────────────────────
    //  Create Link Tests
    // ────────────────────────────────────────────────────────────────

    @Test
    void createLinkWithAliasPersistsTrimmedPublicLink() {
        when(linkRepository.existsByShortCode("custom-code")).thenReturn(false);
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            link.setId(42L);
            return link;
        });

        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl(" https://example.com/path ")
                .alias(" custom-code ")
                .build();

        LinkResponse response = linkService.createLink(request);

        assertThat(response.getShortCode()).isEqualTo("custom-code");
        assertThat(response.getLongUrl()).isEqualTo("https://example.com/path");
        assertThat(response.getFullShortUrl()).isEqualTo(BASE_URL + "/custom-code");
        assertThat(response.getStatus()).isEqualTo("Active");

        ArgumentCaptor<Link> linkCaptor = ArgumentCaptor.forClass(Link.class);
        verify(linkRepository).save(linkCaptor.capture());
        assertThat(linkCaptor.getValue().getLongUrl()).isEqualTo("https://example.com/path");
        assertThat(linkCaptor.getValue().getIsActive()).isTrue();
        assertThat(linkCaptor.getValue().getIsPrivate()).isFalse();
    }

    @Test
    void createLinkWithoutAliasGeneratesCodeFromSavedIdAndOffset() {
        when(shortCodeGenerator.encode(100_000_042L)).thenReturn("5WC3o");
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            if (link.getId() == null) {
                link.setId(42L);
            }
            return link;
        });

        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com/generated")
                .build();

        LinkResponse response = linkService.createLink(request);

        assertThat(response.getShortCode()).isEqualTo("5WC3o");
        assertThat(response.getFullShortUrl()).isEqualTo(BASE_URL + "/5WC3o");
        verify(shortCodeGenerator).encode(100_000_042L);
        verify(linkRepository, times(2)).save(any(Link.class));
    }

    @Test
    void createLinkRejectsDuplicateAliasBeforeSaving() {
        when(linkRepository.existsByShortCode("taken")).thenReturn(true);

        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com")
                .alias("taken")
                .build();

        assertThatThrownBy(() -> linkService.createLink(request))
                .isInstanceOf(AliasAlreadyExistsException.class)
                .hasMessage("Alias already taken: taken");

        verify(linkRepository, never()).save(any(Link.class));
    }

    @Test
    void createPrivateLinkRequiresPassword() {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com/private")
                .isPrivate(true)
                .build();

        assertThatThrownBy(() -> linkService.createLink(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Password is required for private links");

        verify(linkRepository, never()).save(any(Link.class));
    }

    // ────────────────────────────────────────────────────────────────
    //  Resolve & Track Tests (updated signatures)
    // ────────────────────────────────────────────────────────────────

    @Test
    void resolveAndTrackPublicLinkIncrementsClickCountAndRecordsAnalytics() {
        Link link = activeLink("go", "https://example.com/go");
        link.setId(10L);
        when(linkRepository.findByShortCode("go")).thenReturn(Optional.of(link));

        Map<String, String> utmParams = Map.of("utm_source", "test");

        String longUrl = linkService.resolveAndTrack(
                "go", null,
                "Mozilla/5.0", "https://ref.example/source",
                "192.168.1.1", utmParams
        );

        assertThat(longUrl).isEqualTo("https://example.com/go");
        verify(linkRepository).incrementClickCount("go");
        verify(analyticsService).recordClickAsync(
                eq(10L), eq("Mozilla/5.0"), eq("https://ref.example/source"),
                eq("192.168.1.1"), eq(utmParams)
        );
    }

    @Test
    void resolveAndTrackRejectsInactiveLinkBeforeMutation() {
        Link link = activeLink("inactive", "https://example.com");
        link.setIsActive(false);
        when(linkRepository.findByShortCode("inactive")).thenReturn(Optional.of(link));

        assertThatThrownBy(() -> linkService.resolveAndTrack(
                "inactive", null, null, null, null, null))
                .isInstanceOf(LinkInactiveException.class)
                .hasMessage("Link is inactive: /inactive");

        verify(linkRepository, never()).incrementClickCount(anyString());
        verifyNoInteractions(analyticsService);
    }

    @Test
    void resolveAndTrackRejectsExpiredLinkBeforeMutation() {
        Link link = activeLink("expired", "https://example.com");
        link.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
        when(linkRepository.findByShortCode("expired")).thenReturn(Optional.of(link));

        assertThatThrownBy(() -> linkService.resolveAndTrack(
                "expired", null, null, null, null, null))
                .isInstanceOf(LinkExpiredException.class)
                .hasMessage("Link has expired: /expired");

        verify(linkRepository, never()).incrementClickCount(anyString());
        verifyNoInteractions(analyticsService);
    }

    @Test
    void resolveAndTrackRequiresPasswordForPrivateLink() {
        Link link = privateLink("secret", passwordEncoder.encode("secret123"));
        when(linkRepository.findByShortCode("secret")).thenReturn(Optional.of(link));

        assertThatThrownBy(() -> linkService.resolveAndTrack(
                "secret", null, null, null, null, null))
                .isInstanceOf(PasswordRequiredException.class)
                .hasMessage("This link is password-protected: /secret");

        verify(linkRepository, never()).incrementClickCount(anyString());
        verifyNoInteractions(analyticsService);
    }

    @Test
    void resolveAndTrackRejectsInvalidPrivateLinkPassword() {
        Link link = privateLink("secret", passwordEncoder.encode("secret123"));
        when(linkRepository.findByShortCode("secret")).thenReturn(Optional.of(link));

        assertThatThrownBy(() -> linkService.resolveAndTrack(
                "secret", "wrong", null, null, null, null))
                .isInstanceOf(InvalidPasswordException.class)
                .hasMessage("Invalid password for link: /secret");

        verify(linkRepository, never()).incrementClickCount(anyString());
        verifyNoInteractions(analyticsService);
    }

    @Test
    void resolveAndTrackAcceptsCorrectPrivateLinkPassword() {
        Link link = privateLink("secret", passwordEncoder.encode("secret123"));
        when(linkRepository.findByShortCode("secret")).thenReturn(Optional.of(link));

        String longUrl = linkService.resolveAndTrack(
                "secret", "secret123", "agent", "referer",
                "10.0.0.1", Collections.emptyMap()
        );

        assertThat(longUrl).isEqualTo("https://example.com/private");
        verify(linkRepository).incrementClickCount("secret");
        verify(analyticsService).recordClickAsync(
                eq(99L), eq("agent"), eq("referer"),
                eq("10.0.0.1"), eq(Collections.emptyMap())
        );
    }

    // ────────────────────────────────────────────────────────────────
    //  Delete Link Tests (Postgres + MongoDB cascade)
    // ────────────────────────────────────────────────────────────────

    @Test
    void deleteLinkRemovesAnalyticsAndMongoEventsBeforeParentLink() {
        Link link = activeLink("delete-me", "https://example.com/delete");
        when(linkRepository.findByShortCode("delete-me")).thenReturn(Optional.of(link));

        linkService.deleteLink("delete-me");

        InOrder inOrder = inOrder(analyticsRepository, clickEventRepository, linkRepository);
        // Postgres analytics first
        inOrder.verify(analyticsRepository).deleteByLinkId(99L);
        // MongoDB events second
        inOrder.verify(clickEventRepository).deleteByLinkId(99L);
        // Link itself last
        inOrder.verify(linkRepository).delete(link);
    }

    // ────────────────────────────────────────────────────────────────
    //  Helper methods
    // ────────────────────────────────────────────────────────────────

    private Link activeLink(String shortCode, String longUrl) {
        return Link.builder()
                .id(99L)
                .shortCode(shortCode)
                .longUrl(longUrl)
                .isActive(true)
                .clickCount(0L)
                .isPrivate(false)
                .build();
    }

    private Link privateLink(String shortCode, String passwordHash) {
        return Link.builder()
                .id(99L)
                .shortCode(shortCode)
                .longUrl("https://example.com/private")
                .isActive(true)
                .clickCount(0L)
                .isPrivate(true)
                .passwordHash(passwordHash)
                .build();
    }
}
