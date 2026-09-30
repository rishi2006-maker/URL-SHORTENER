package com.rishi.url_shortener.dto;

import com.rishi.url_shortener.entity.Link;
import lombok.*;

import java.time.Instant;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Lightweight DTO for Redis-cached link data.
 * Contains only the fields needed for the redirect hot path
 * to avoid deserializing the entire Link entity from cache.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CachedLink {

    private Long linkId;
    private String longUrl;
    @JsonProperty("isActive")
    private Boolean isActive;
    private Instant expiresAt;
    @JsonProperty("isPrivate")
    private Boolean isPrivate;
    private String passwordHash;

    /**
     * Creates a CachedLink from a full Link entity.
     */
    public static CachedLink fromEntity(Link link) {
        return CachedLink.builder()
                .linkId(link.getId())
                .longUrl(link.getLongUrl())
                .isActive(link.getIsActive())
                .expiresAt(link.getExpiresAt())
                .isPrivate(link.getIsPrivate())
                .passwordHash(link.getPasswordHash())
                .build();
    }

    /**
     * Checks whether this cached link has passed its expiry time.
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isExpired() {
        return expiresAt != null && Instant.now().isAfter(expiresAt);
    }
}
