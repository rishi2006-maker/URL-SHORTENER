package com.rishi.url_shortener.dto;

import com.rishi.url_shortener.entity.Link;
import lombok.*;

import java.time.Instant;

/**
 * Response DTO for link data sent to the frontend.
 * Mirrors the shape the Next.js UI expects.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LinkResponse {

    private Long id;
    private String shortCode;
    private String longUrl;
    private String title;
    private Boolean isActive;
    private Long clickCount;
    private Instant expiresAt;
    private Instant createdAt;
    private Instant updatedAt;
    private String fullShortUrl;
    private String status;
    private Boolean isPrivate;
    private String qrCodeUrl;

    /**
     * Factory method to convert a Link entity to a LinkResponse.
     *
     * @param link    the Link entity
     * @param baseUrl the base URL for constructing the full short URL (e.g., "http://localhost:8080")
     */
    public static LinkResponse fromEntity(Link link, String baseUrl) {
        String status;
        if (!link.getIsActive()) {
            status = "Inactive";
        } else if (link.isExpired()) {
            status = "Expired";
        } else {
            status = "Active";
        }

        return LinkResponse.builder()
                .id(link.getId())
                .shortCode(link.getShortCode())
                .longUrl(link.getLongUrl())
                .title(link.getTitle())
                .isActive(link.getIsActive())
                .clickCount(link.getClickCount())
                .expiresAt(link.getExpiresAt())
                .createdAt(link.getCreatedAt())
                .updatedAt(link.getUpdatedAt())
                .fullShortUrl(baseUrl + "/" + link.getShortCode())
                .qrCodeUrl(baseUrl + "/api/links/" + link.getShortCode() + "/qr")
                .status(status)
                .isPrivate(link.getIsPrivate())
                .build();
    }
}
