package com.rishi.url_shortener.service;

import com.rishi.url_shortener.dto.LinkStatsResponse;
import com.rishi.url_shortener.entity.ClickEvent;
import com.rishi.url_shortener.entity.Link;
import com.rishi.url_shortener.exception.LinkNotFoundException;
import com.rishi.url_shortener.repository.ClickEventRepository;
import com.rishi.url_shortener.repository.LinkAnalyticsDailyRepository;
import com.rishi.url_shortener.repository.LinkRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsService.class);

    private final LinkAnalyticsDailyRepository analyticsRepository;
    private final LinkRepository linkRepository;
    private final ClickEventRepository clickEventRepository;
    private final GeoIpService geoIpService;

    /**
     * Records a click event asynchronously to both MongoDB (raw event)
     * and PostgreSQL (daily aggregate).
     *
     * This is the fire-and-forget analytics path — it must never slow
     * down or block the redirect response.
     *
     * <b>Failure handling</b>: If MongoDB or PostgreSQL writes fail,
     * the error is logged with full context as a structured dead-letter
     * entry so it can be investigated or replayed later. The redirect
     * response is never affected.
     *
     * @param linkId    the database ID of the link that was clicked
     * @param userAgent User-Agent header from the client request
     * @param referer   Referer header from the client request
     * @param clientIp  real client IP address (extracted from X-Forwarded-For or remoteAddr)
     * @param utmParams map of UTM marketing parameters (utm_source, utm_medium, etc.)
     */
    @Async
    @Transactional
    public void recordClickAsync(Long linkId, String userAgent, String referer,
                                  String clientIp, Map<String, String> utmParams) {
        // ── Device type classification ──────────────────────────────
        String deviceType = classifyDeviceType(userAgent);

        // ── Browser extraction ──────────────────────────────────────
        String browser = extractBrowser(userAgent);

        // ── Operating system extraction ─────────────────────────────
        String operatingSystem = extractOperatingSystem(userAgent);

        // ── Referrer domain extraction ──────────────────────────────
        String referrerDomain = extractReferrerDomain(referer);

        // ── GeoIP resolution (before hashing — needs raw IP) ─────────
        String countryCode = geoIpService.resolveCountryCode(clientIp);

        // ── IP hashing for GDPR compliance ──────────────────────────
        String hashedIp = hashIpAddress(clientIp);

        LocalDate today = LocalDate.now();

        // ── Save raw event to MongoDB ───────────────────────────────
        Link link = linkRepository.findById(linkId).orElse(null);
        if (link != null) {
            try {
                ClickEvent clickEvent = ClickEvent.builder()
                        .shortCode(link.getShortCode())
                        .linkId(link.getId())
                        .timestamp(Instant.now())
                        .ipAddress(hashedIp)
                        .userAgent(userAgent)
                        .browser(browser)
                        .operatingSystem(operatingSystem)
                        .deviceType(deviceType)
                        .referer(referer)
                        .referrerDomain(referrerDomain)
                        .country(countryCode)
                        // UTM parameters from query string
                        .utmSource(utmParams != null ? utmParams.get("utm_source") : null)
                        .utmMedium(utmParams != null ? utmParams.get("utm_medium") : null)
                        .utmCampaign(utmParams != null ? utmParams.get("utm_campaign") : null)
                        .utmTerm(utmParams != null ? utmParams.get("utm_term") : null)
                        .utmContent(utmParams != null ? utmParams.get("utm_content") : null)
                        .build();
                clickEventRepository.save(clickEvent);
            } catch (Exception e) {
                // Dead-letter log: structured error with full context for replay
                log.error("[DEAD-LETTER] MongoDB click event save failed | linkId={} shortCode={} deviceType={} country={} referrer={} error={}",
                        linkId, link.getShortCode(), deviceType, countryCode, referrerDomain, e.getMessage(), e);
            }
        }

        // ── Atomic upsert to PostgreSQL daily aggregates ────────────
        try {
            analyticsRepository.upsertClickEvent(linkId, today, countryCode, deviceType, referrerDomain);
        } catch (Exception e) {
            // Dead-letter log: structured error with full context for replay
            log.error("[DEAD-LETTER] PostgreSQL analytics upsert failed | linkId={} date={} country={} device={} referrer={} error={}",
                    linkId, today, countryCode, deviceType, referrerDomain, e.getMessage(), e);
        }
    }

    /**
     * Retrieves aggregated daily stats for a specific short link.
     */
    @Transactional(readOnly = true)
    public List<LinkStatsResponse> getStats(String shortCode) {
        Link link = linkRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new LinkNotFoundException(shortCode));

        return analyticsRepository.findByLinkIdOrderByDateDesc(link.getId())
                .stream()
                .map(LinkStatsResponse::fromEntity)
                .collect(Collectors.toList());
    }

    /**
     * Exports aggregated daily stats for a specific short link as a CSV file.
     */
    @Transactional(readOnly = true)
    public Resource exportStatsToCsv(String shortCode) {
        List<LinkStatsResponse> stats = getStats(shortCode);

        StringBuilder csv = new StringBuilder();
        // CSV Header
        csv.append("Date,Click Count,Country Code,Device Type,Referrer Domain\n");

        for (LinkStatsResponse stat : stats) {
            csv.append(stat.getDate()).append(",")
               .append(stat.getClickCount()).append(",")
               .append(escapeCsvField(stat.getCountryCode())).append(",")
               .append(escapeCsvField(stat.getDeviceType())).append(",")
               .append(escapeCsvField(stat.getReferrerDomain())).append("\n");
        }

        byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
        return new ByteArrayResource(bytes);
    }

    private String escapeCsvField(String field) {
        if (field == null) return "";
        if (field.contains(",") || field.contains("\"") || field.contains("\n")) {
            return "\"" + field.replace("\"", "\"\"") + "\"";
        }
        return field;
    }

    // ────────────────────────────────────────────────────────────────
    //  Private helper methods
    // ────────────────────────────────────────────────────────────────

    /**
     * Classifies the device type from the User-Agent string.
     * Order matters: tablets must be checked before mobile,
     * since some tablet UAs also contain "Mobile".
     */
    String classifyDeviceType(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "UNKNOWN";
        }
        String ua = userAgent.toLowerCase();

        // Tablets first — iPad, Android tablets (no "Mobile" token), Kindle
        if (ua.contains("ipad") || ua.contains("tablet")
                || (ua.contains("android") && !ua.contains("mobile"))
                || ua.contains("kindle") || ua.contains("silk")) {
            return "TABLET";
        }

        // Mobile devices
        if (ua.contains("mobile") || ua.contains("iphone")
                || ua.contains("ipod") || ua.contains("android")
                || ua.contains("windows phone") || ua.contains("opera mini")
                || ua.contains("opera mobi")) {
            return "MOBILE";
        }

        return "DESKTOP";
    }

    /**
     * Extracts the browser name from the User-Agent string.
     * Checks more specific browsers first to avoid false positives
     * (e.g., Chrome UA also contains "Safari").
     */
    String extractBrowser(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Unknown";
        }
        String ua = userAgent.toLowerCase();

        // Order matters — more specific checks first
        if (ua.contains("edg/") || ua.contains("edge/")) return "Edge";
        if (ua.contains("opr/") || ua.contains("opera")) return "Opera";
        if (ua.contains("brave")) return "Brave";
        if (ua.contains("vivaldi")) return "Vivaldi";
        if (ua.contains("samsung")) return "Samsung Internet";
        if (ua.contains("ucbrowser")) return "UC Browser";
        if (ua.contains("firefox") || ua.contains("fxios")) return "Firefox";
        if (ua.contains("crios")) return "Chrome"; // Chrome on iOS
        if (ua.contains("chrome") && !ua.contains("chromium")) return "Chrome";
        if (ua.contains("chromium")) return "Chromium";
        if (ua.contains("safari") && !ua.contains("chrome")) return "Safari";
        if (ua.contains("msie") || ua.contains("trident")) return "Internet Explorer";

        return "Other";
    }

    /**
     * Extracts the operating system from the User-Agent string.
     */
    String extractOperatingSystem(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Unknown";
        }
        String ua = userAgent.toLowerCase();

        if (ua.contains("windows nt 10") || ua.contains("windows nt 11")) return "Windows 10/11";
        if (ua.contains("windows nt 6.3")) return "Windows 8.1";
        if (ua.contains("windows nt 6.1")) return "Windows 7";
        if (ua.contains("windows")) return "Windows";
        // iOS must be checked BEFORE macOS — iPhone/iPad UAs contain "Mac OS X"
        if (ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod")) return "iOS";
        if (ua.contains("mac os x") || ua.contains("macintosh")) return "macOS";
        if (ua.contains("cros")) return "Chrome OS";
        if (ua.contains("android")) return "Android";
        if (ua.contains("linux")) return "Linux";

        return "Other";
    }

    /**
     * Extracts the domain from a Referer URL.
     * Returns "direct" if no referer is present.
     */
    private String extractReferrerDomain(String referer) {
        if (referer == null || referer.isBlank()) {
            return "direct";
        }
        try {
            java.net.URI uri = new java.net.URI(referer);
            String host = uri.getHost();
            return host != null ? host : "direct";
        } catch (Exception e) {
            return "unknown";
        }
    }

    /**
     * Hashes an IP address using SHA-256 for GDPR compliance.
     * Raw IP addresses must never be stored in the database.
     */
    String hashIpAddress(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) {
            return "unknown";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(ipAddress.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            log.error("SHA-256 algorithm not available for IP hashing", e);
            return "hash-error";
        }
    }
}
