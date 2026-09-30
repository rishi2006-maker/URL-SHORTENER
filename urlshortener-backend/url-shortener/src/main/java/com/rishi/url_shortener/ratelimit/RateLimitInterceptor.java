package com.rishi.url_shortener.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Spring MVC interceptor that enforces per-IP rate limits on all endpoints.
 * <p>
 * Determines the rate limit category based on the request path and HTTP method,
 * then delegates to {@link RateLimiterService} for the allow/deny decision.
 * <p>
 * On success: adds {@code X-RateLimit-*} response headers and proceeds.
 * On failure: returns 429 Too Many Requests with {@code Retry-After} header
 * and short-circuits before reaching the controller (no DB cost).
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiterService rateLimiterService;
    private final RateLimitConfig rateLimitConfig;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws Exception {

        // Skip rate limiting for actuator, swagger, and static resources
        String path = request.getRequestURI();
        if (path.startsWith("/actuator") || path.startsWith("/swagger")
                || path.startsWith("/v3/api-docs") || path.startsWith("/webjars")) {
            return true;
        }

        String method = request.getMethod();
        String clientIp = extractClientIp(request);

        // Determine rate limit category and limit
        String category;
        int limit;

        if ("POST".equalsIgnoreCase(method) && path.equals("/api/links")) {
            category = "create";
            limit = rateLimitConfig.getCreate();
        } else if ("GET".equalsIgnoreCase(method) && !path.startsWith("/api/") && !path.startsWith("/api/")) {
            // Redirect endpoint: GET /{code}
            category = "redirect";
            limit = rateLimitConfig.getRedirect();
        } else if ("GET".equalsIgnoreCase(method) && path.startsWith("/api/")) {
            category = "read";
            limit = rateLimitConfig.getRead();
        } else if ("PATCH".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method)) {
            category = "write";
            limit = rateLimitConfig.getWrite();
        } else {
            // OPTIONS, HEAD, etc. — don't rate limit
            return true;
        }

        RateLimitResult result = rateLimiterService.tryConsume(
                category, clientIp, limit, rateLimitConfig.getWindowSeconds());

        // Always add rate limit headers
        response.setHeader("X-RateLimit-Limit", String.valueOf(result.getLimit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(result.getRemaining()));
        response.setHeader("X-RateLimit-Reset", String.valueOf(result.getResetEpochSeconds()));

        if (!result.isAllowed()) {
            response.setHeader("Retry-After", String.valueOf(result.getRetryAfterSeconds()));
            response.setStatus(429);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"status\":429,"
                    + "\"error\":\"Too Many Requests\","
                    + "\"message\":\"Rate limit exceeded. Try again in "
                    + result.getRetryAfterSeconds() + "s\"}"
            );
            return false; // Short-circuit — controller never reached
        }

        return true;
    }

    /**
     * Extracts the real client IP address from the request.
     * Handles reverse-proxy scenarios by checking X-Forwarded-For
     * and X-Real-IP headers before falling back to remoteAddr.
     */
    private String extractClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }

        String xRealIp = request.getHeader("X-Real-IP");
        if (xRealIp != null && !xRealIp.isBlank()) {
            return xRealIp.trim();
        }

        return request.getRemoteAddr();
    }
}
