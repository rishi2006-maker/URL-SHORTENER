package com.rishi.url_shortener.controller;

import com.rishi.url_shortener.service.LinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Handles the redirect from short URL to the original destination.
 * Uses 302 (temporary redirect) so browsers always hit the server,
 * allowing analytics tracking on every click.
 *
 * This is a @Controller (not @RestController) because it performs
 * an HTTP redirect rather than returning a response body.
 */
@Controller
@RequiredArgsConstructor
@Tag(name = "Redirect", description = "Short URL redirect endpoint")
public class RedirectController {

    private final LinkService linkService;

    /**
     * GET /{code}?password=secret → 302 redirect to the long URL.
     *
     * Extracts analytics data from the request:
     * - User-Agent and Referer headers
     * - Client IP address (handles reverse-proxy X-Forwarded-For)
     * - UTM marketing parameters from the query string
     *
     * If the link is not found, expired, or inactive, the service layer
     * throws an exception which is handled by GlobalExceptionHandler,
     * returning the appropriate JSON error (404, 410, 401).
     *
     * @param code     the short code
     * @param password optional password for private links
     */
    @GetMapping("/{code}")
    @Operation(summary = "Redirect to the original URL",
               description = "Resolves a short code and redirects with 302. Tracks analytics asynchronously.")
    @ApiResponse(responseCode = "302", description = "Redirect to destination URL")
    @ApiResponse(responseCode = "404", description = "Short code not found")
    @ApiResponse(responseCode = "410", description = "Link expired or inactive")
    @ApiResponse(responseCode = "401", description = "Password required or invalid")
    @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
    public void redirect(
            @Parameter(description = "The short code to resolve")
            @PathVariable String code,
            @Parameter(description = "Password for private links")
            @RequestParam(required = false) String password,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        String userAgent = request.getHeader("User-Agent");
        String referer = request.getHeader("Referer");
        String clientIp = extractClientIp(request);
        Map<String, String> utmParams = extractUtmParams(request);

        String longUrl = linkService.resolveAndTrack(code, password, userAgent, referer, clientIp, utmParams);
        response.setStatus(HttpStatus.FOUND.value()); // 302
        response.sendRedirect(longUrl);
    }

    /**
     * Extracts the real client IP address from the request.
     * Handles reverse-proxy scenarios by checking X-Forwarded-For
     * and X-Real-IP headers before falling back to remoteAddr.
     */
    private String extractClientIp(HttpServletRequest request) {
        // X-Forwarded-For may contain a chain: "client, proxy1, proxy2"
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            // Take the first (original client) IP
            return xForwardedFor.split(",")[0].trim();
        }

        String xRealIp = request.getHeader("X-Real-IP");
        if (xRealIp != null && !xRealIp.isBlank()) {
            return xRealIp.trim();
        }

        return request.getRemoteAddr();
    }

    /**
     * Extracts UTM marketing parameters from the request query string.
     * Supports: utm_source, utm_medium, utm_campaign, utm_term, utm_content.
     */
    private Map<String, String> extractUtmParams(HttpServletRequest request) {
        Map<String, String> utmParams = new HashMap<>();

        String[] utmKeys = {"utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content"};
        for (String key : utmKeys) {
            String value = request.getParameter(key);
            if (value != null && !value.isBlank()) {
                utmParams.put(key, value.trim());
            }
        }

        return utmParams;
    }
}
