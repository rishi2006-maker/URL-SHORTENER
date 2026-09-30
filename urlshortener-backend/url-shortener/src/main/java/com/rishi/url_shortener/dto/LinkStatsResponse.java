package com.rishi.url_shortener.dto;

import com.rishi.url_shortener.entity.LinkAnalyticsDaily;
import lombok.*;

import java.time.LocalDate;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LinkStatsResponse {

    private LocalDate date;
    private Long clickCount;
    private String countryCode;
    private String deviceType;
    private String referrerDomain;

    public static LinkStatsResponse fromEntity(LinkAnalyticsDaily entity) {
        return LinkStatsResponse.builder()
                .date(entity.getDate())
                .clickCount(entity.getClickCount())
                .countryCode(entity.getCountryCode())
                .deviceType(entity.getDeviceType())
                .referrerDomain(entity.getReferrerDomain())
                .build();
    }
}
