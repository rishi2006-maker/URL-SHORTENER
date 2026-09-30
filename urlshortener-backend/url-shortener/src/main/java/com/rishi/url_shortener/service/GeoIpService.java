package com.rishi.url_shortener.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;

/**
 * Resolves client IP addresses to ISO 3166-1 alpha-2 country codes.
 * <p>
 * <b>Configuration</b>: Set {@code app.geoip.database-path} to the absolute path
 * of a MaxMind GeoLite2-Country.mmdb file. If the path is empty or the file
 * does not exist, all lookups gracefully return {@code "XX"} (unknown).
 * <p>
 * <b>To enable GeoIP resolution</b>:
 * <ol>
 *   <li>Sign up for a free MaxMind account at https://www.maxmind.com</li>
 *   <li>Download the GeoLite2-Country.mmdb file</li>
 *   <li>Set the environment variable: {@code GEOIP_DATABASE_PATH=/path/to/GeoLite2-Country.mmdb}</li>
 * </ol>
 * <p>
 * <b>Performance</b>: The .mmdb file is memory-mapped by MaxMind's reader,
 * so lookups are ~1µs with no network calls.
 */
@Service
public class GeoIpService {

    private static final Logger log = LoggerFactory.getLogger(GeoIpService.class);

    /** ISO 3166-1 code for "unknown country". */
    private static final String UNKNOWN_COUNTRY = "XX";

    @Value("${app.geoip.database-path:}")
    private String databasePath;

    private com.maxmind.geoip2.DatabaseReader geoReader;

    @PostConstruct
    public void init() {
        if (databasePath == null || databasePath.isBlank()) {
            log.info("GeoIP disabled — no database path configured (set GEOIP_DATABASE_PATH to enable)");
            return;
        }

        File dbFile = new File(databasePath);
        if (!dbFile.exists() || !dbFile.isFile()) {
            log.warn("GeoIP disabled — database file not found at: {}", databasePath);
            return;
        }

        try {
            geoReader = new com.maxmind.geoip2.DatabaseReader.Builder(dbFile).build();
            log.info("GeoIP enabled — loaded MaxMind database from: {}", databasePath);
        } catch (IOException e) {
            log.error("Failed to initialize MaxMind GeoIP reader from: {}", databasePath, e);
        }
    }

    @PreDestroy
    public void destroy() {
        if (geoReader != null) {
            try {
                geoReader.close();
            } catch (IOException e) {
                log.warn("Error closing GeoIP database reader", e);
            }
        }
    }

    /**
     * Resolves an IP address to a two-letter country code.
     *
     * @param ipAddress the client IP (raw — needed for GeoIP lookup)
     * @return ISO 3166-1 alpha-2 country code, or {@code "XX"} if resolution fails
     */
    public String resolveCountryCode(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) {
            return UNKNOWN_COUNTRY;
        }

        if (geoReader == null) {
            return UNKNOWN_COUNTRY;
        }

        try {
            InetAddress addr = InetAddress.getByName(ipAddress);
            com.maxmind.geoip2.model.CountryResponse response = geoReader.country(addr);
            String isoCode = response.getCountry().getIsoCode();
            return isoCode != null ? isoCode : UNKNOWN_COUNTRY;
        } catch (com.maxmind.geoip2.exception.AddressNotFoundException e) {
            // Private/local IPs won't be in the database — this is expected
            return UNKNOWN_COUNTRY;
        } catch (Exception e) {
            log.debug("GeoIP lookup failed for IP [{}]: {}", ipAddress, e.getMessage());
            return UNKNOWN_COUNTRY;
        }
    }
}
