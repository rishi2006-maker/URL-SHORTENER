package com.rishi.url_shortener.config;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

/**
 * Servlet filter that logs every HTTP request with method, path, status, and latency.
 * Also generates a unique request ID (X-Request-Id) for log correlation.
 * <p>
 * Runs as the outermost filter so it captures the full request lifecycle
 * including rate limiting, security, and controller execution.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final String MDC_REQUEST_ID = "requestId";

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse,
                         FilterChain chain) throws IOException, ServletException {

        HttpServletRequest request = (HttpServletRequest) servletRequest;
        HttpServletResponse response = (HttpServletResponse) servletResponse;

        // Generate or reuse a request ID
        String requestId = request.getHeader(REQUEST_ID_HEADER);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString().substring(0, 8);
        }

        // Set MDC for structured logging and add response header
        MDC.put(MDC_REQUEST_ID, requestId);
        response.setHeader(REQUEST_ID_HEADER, requestId);

        long startTime = System.currentTimeMillis();

        try {
            chain.doFilter(request, response);
        } finally {
            long latencyMs = System.currentTimeMillis() - startTime;

            // Skip logging for actuator and static resources
            String path = request.getRequestURI();
            if (!path.startsWith("/actuator") && !path.startsWith("/webjars")) {
                log.info("{} {} → {} ({}ms)",
                        request.getMethod(),
                        path,
                        response.getStatus(),
                        latencyMs);
            }

            MDC.remove(MDC_REQUEST_ID);
        }
    }
}
