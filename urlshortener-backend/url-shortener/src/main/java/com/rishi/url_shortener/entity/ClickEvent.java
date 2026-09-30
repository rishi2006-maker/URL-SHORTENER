package com.rishi.url_shortener.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "click_events")
@CompoundIndex(name = "linkId_timestamp_idx", def = "{'linkId': 1, 'timestamp': -1}")
public class ClickEvent {

    @Id
    private String id;

    @Indexed
    private String shortCode;

    private Long linkId;

    // TTL index: expire after 90 days (90 * 24 * 60 * 60 = 7776000 seconds)
    @Indexed(expireAfterSeconds = 7776000)
    private Instant timestamp;

    private String ipAddress;
    private String userAgent;
    private String browser;
    private String operatingSystem;
    private String deviceType;
    private String referer;
    private String referrerDomain;
    private String country;
    private String city;

    // UTM parameters
    private String utmSource;
    private String utmMedium;
    private String utmCampaign;
    private String utmTerm;
    private String utmContent;
}
