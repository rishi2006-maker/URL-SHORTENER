package com.rishi.url_shortener.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

/**
 * JPA entity mapping to the link_analytics_daily table.
 * Stores aggregated daily statistics for each short link.
 */
@Entity
@Table(name = "link_analytics_daily", uniqueConstraints = {
        @UniqueConstraint(name = "idx_analytics_composite", columnNames = {"link_id", "date", "country_code", "device_type", "referrer_domain"})
}, indexes = {
        @Index(name = "idx_analytics_link_id", columnList = "link_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LinkAnalyticsDaily {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "link_id", nullable = false)
    private Link link;

    @Column(name = "date", nullable = false)
    private LocalDate date;

    @Builder.Default
    @Column(name = "click_count", nullable = false)
    private Long clickCount = 0L;

    @Column(name = "country_code", length = 2)
    private String countryCode;

    @Column(name = "device_type", length = 20)
    private String deviceType;

    @Column(name = "referrer_domain", length = 255)
    private String referrerDomain;
}
