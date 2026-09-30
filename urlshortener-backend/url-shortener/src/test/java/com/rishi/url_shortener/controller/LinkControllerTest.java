package com.rishi.url_shortener.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rishi.url_shortener.dto.CreateLinkRequest;
import com.rishi.url_shortener.dto.LinkResponse;
import com.rishi.url_shortener.dto.LinkStatsResponse;
import com.rishi.url_shortener.dto.UpdateLinkRequest;
import com.rishi.url_shortener.exception.LinkNotFoundException;
import com.rishi.url_shortener.ratelimit.RateLimitInterceptor;
import com.rishi.url_shortener.ratelimit.RateLimiterService;
import com.rishi.url_shortener.service.AnalyticsService;
import com.rishi.url_shortener.service.LinkService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LinkController.class)
@AutoConfigureMockMvc(addFilters = false)
class LinkControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private LinkService linkService;

    @MockitoBean
    private AnalyticsService analyticsService;

    @MockitoBean
    private RateLimiterService rateLimiterService;

    @MockitoBean
    private RateLimitInterceptor rateLimitInterceptor;

    @org.junit.jupiter.api.BeforeEach
    void setUp() throws Exception {
        when(rateLimitInterceptor.preHandle(any(), any(), any())).thenReturn(true);
    }

    @Test
    void createLinkReturnsCreatedResponse() throws Exception {
        LinkResponse response = LinkResponse.builder()
                .id(42L)
                .shortCode("docs")
                .longUrl("https://example.com/docs")
                .isActive(true)
                .clickCount(0L)
                .createdAt(Instant.parse("2026-06-25T05:00:00Z"))
                .updatedAt(Instant.parse("2026-06-25T05:00:00Z"))
                .fullShortUrl("http://localhost:8080/docs")
                .status("Active")
                .isPrivate(false)
                .build();

        when(linkService.createLink(any(CreateLinkRequest.class))).thenReturn(response);

        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("https://example.com/docs")
                .alias("docs")
                .expiryDays(30)
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.shortCode").value("docs"))
                .andExpect(jsonPath("$.longUrl").value("https://example.com/docs"))
                .andExpect(jsonPath("$.fullShortUrl").value("http://localhost:8080/docs"))
                .andExpect(jsonPath("$.status").value("Active"));

        ArgumentCaptor<CreateLinkRequest> requestCaptor = ArgumentCaptor.forClass(CreateLinkRequest.class);
        verify(linkService).createLink(requestCaptor.capture());
        assertThat(requestCaptor.getValue().getAlias()).isEqualTo("docs");
        assertThat(requestCaptor.getValue().getExpiryDays()).isEqualTo(30);
    }

    @Test
    void createLinkRejectsInvalidUrlBeforeServiceLayer() throws Exception {
        CreateLinkRequest request = CreateLinkRequest.builder()
                .longUrl("example.com/no-scheme")
                .build();

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.fieldErrors.longUrl", notNullValue()));

        verify(linkService, never()).createLink(any(CreateLinkRequest.class));
    }

    @Test
    void getLinkReturnsSingleLinkDetails() throws Exception {
        LinkResponse response = LinkResponse.builder()
                .id(7L)
                .shortCode("gh")
                .longUrl("https://github.com")
                .isActive(true)
                .clickCount(3L)
                .status("Active")
                .isPrivate(false)
                .build();

        when(linkService.getLink("gh")).thenReturn(response);

        mockMvc.perform(get("/api/links/gh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value("gh"))
                .andExpect(jsonPath("$.clickCount").value(3))
                .andExpect(jsonPath("$.status").value("Active"));
    }

    @Test
    void getLinkNotFoundReturnsStructuredError() throws Exception {
        when(linkService.getLink("missing")).thenThrow(new LinkNotFoundException("missing"));

        mockMvc.perform(get("/api/links/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Link not found: /missing"));
    }

    @Test
    void updateLinkReturnsUpdatedResponse() throws Exception {
        LinkResponse response = LinkResponse.builder()
                .id(9L)
                .shortCode("edit-me")
                .longUrl("https://example.com")
                .title("Updated Title")
                .isActive(false)
                .clickCount(0L)
                .status("Inactive")
                .isPrivate(false)
                .build();

        when(linkService.updateLink(any(String.class), any(UpdateLinkRequest.class))).thenReturn(response);

        UpdateLinkRequest request = UpdateLinkRequest.builder()
                .title("Updated Title")
                .isActive(false)
                .build();

        mockMvc.perform(patch("/api/links/edit-me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated Title"))
                .andExpect(jsonPath("$.isActive").value(false))
                .andExpect(jsonPath("$.status").value("Inactive"));
    }

    @Test
    void deleteLinkReturnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/links/old-code"))
                .andExpect(status().isNoContent());

        verify(linkService).deleteLink("old-code");
    }

    @Test
    void getLinkStatsReturnsAnalyticsRows() throws Exception {
        LinkStatsResponse row = LinkStatsResponse.builder()
                .date(LocalDate.of(2026, 6, 25))
                .clickCount(5L)
                .countryCode("US")
                .deviceType("DESKTOP")
                .referrerDomain("direct")
                .build();

        when(analyticsService.getStats("stats-code")).thenReturn(List.of(row));

        mockMvc.perform(get("/api/links/stats-code/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].date").value("2026-06-25"))
                .andExpect(jsonPath("$[0].clickCount").value(5))
                .andExpect(jsonPath("$[0].deviceType").value("DESKTOP"))
                .andExpect(jsonPath("$[0].referrerDomain").value("direct"));
    }
}
