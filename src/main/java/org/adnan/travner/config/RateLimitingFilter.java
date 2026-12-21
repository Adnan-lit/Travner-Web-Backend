package org.adnan.travner.config;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.adnan.travner.security.UserPrincipal;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Rate limiting filter to prevent abuse of API endpoints
 */
@Component
@Order(1)
@Slf4j
@RequiredArgsConstructor
public class RateLimitingFilter implements Filter {

    private final RateLimiter rateLimiter;
    private final ClientAddressResolver clientAddressResolver;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        // Skip rate limiting for health checks and static resources
        String requestPath = httpRequest.getRequestURI();
        if (isExcludedPath(requestPath)) {
            chain.doFilter(request, response);
            return;
        }

        // Get client identifier (IP address or user ID if authenticated)
        String clientId = getClientIdentifier(httpRequest);
        
        // Apply rate limiting based on endpoint type
        RateLimitDecision decision = getRateLimitDecision(httpRequest, clientId);
        
        if (decision.allowed()) {
            chain.doFilter(request, response);
        } else {
            log.warn("Rate limit exceeded [trace={}] for client: {} on path: {}",
                    org.slf4j.MDC.get(CorrelationIdFilter.MDC_KEY), clientId, requestPath);
            httpResponse.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            httpResponse.setContentType("application/json");
            httpResponse.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            String traceId = org.slf4j.MDC.get(CorrelationIdFilter.MDC_KEY);
            if (traceId == null || traceId.isBlank()) {
                traceId = java.util.UUID.randomUUID().toString();
            }
            httpResponse.setHeader(CorrelationIdFilter.HEADER, traceId);
            httpResponse.getWriter().write(
                    "{\"success\":false,\"code\":\"RATE_LIMITED\","
                            + "\"message\":\"Rate limit exceeded. Please try again later.\","
                            + "\"traceId\":\"" + traceId + "\"}");
        }
    }

    private boolean isExcludedPath(String path) {
        return path.startsWith("/actuator/health") ||
               path.startsWith("/actuator/info") ||
               path.startsWith("/swagger-ui") ||
               path.startsWith("/v3/api-docs") ||
               path.startsWith("/error");
    }

    private String getClientIdentifier(HttpServletRequest request) {
        // Spring Security has already authenticated the request (its filters run first), so a
        // signed-in caller gets one bucket per account whatever X-Forwarded-For claims.
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof UserPrincipal principal
                && principal.getId() != null && !principal.getId().isBlank()) {
            return "user:" + principal.getId();
        }
        return "ip:" + clientAddressResolver.resolveClientIp(request);
    }

    private RateLimitDecision getRateLimitDecision(HttpServletRequest request, String clientId) {
        String path = request.getRequestURI();
        
        // Different rate limits for different endpoint types
        if (path.startsWith("/api/public/register")) {
            return rateLimiter.allowLogin(clientId);
        } else if (path.startsWith("/api/media/upload") || path.startsWith("/api/chat/upload")) {
            return rateLimiter.allowUpload(clientId);
        } else if (path.startsWith("/api/ai/") && !path.equals("/api/ai/health")
                && !path.equals("/api/ai/models")) {
            // Per minute first: a request it refuses must not spend the daily quota.
            RateLimitDecision perMinute = rateLimiter.allowAi(clientId);
            return perMinute.allowed() ? rateLimiter.allowAiDaily(clientId) : perMinute;
        } else if (path.startsWith("/api/chat/") || path.startsWith("/ws/")) {
            return rateLimiter.allowChat(clientId);
        } else {
            return rateLimiter.allowApi(clientId);
        }
    }
}
