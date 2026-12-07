package com.linksnap.linksnap.ratelimit;

import com.linksnap.linksnap.config.RateLimitProperties;
import com.linksnap.linksnap.exception.RateLimitExceededException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Applies the per-IP limit to link creation. Registered for {@code /api/urls} by
 * {@link com.linksnap.linksnap.config.WebConfig}; only {@code POST} is limited.
 *
 * <p>It runs before the request body is read and validated, so rejected attempts count
 * too. The client is identified by {@link HttpServletRequest#getRemoteAddr()}: behind a
 * reverse proxy or load balancer that is the proxy's address unless forwarded headers are
 * enabled (see {@code server.forward-headers-strategy} in application.properties).
 * Addresses are kept in memory only while their bucket is refilling, and never logged.
 */
@Component
public class LinkCreationRateLimitInterceptor implements HandlerInterceptor {

    private final TokenBucketRateLimiter limiter;

    public LinkCreationRateLimitInterceptor(RateLimitProperties properties, Clock clock) {
        this.limiter = new TokenBucketRateLimiter(
                properties.capacity(), properties.refillPeriod(), properties.maxTrackedClients(), clock);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {

        if (!"POST".equals(request.getMethod())) {
            return true;
        }

        TokenBucketRateLimiter.Decision decision = limiter.tryAcquire(ClientKeys.forAddress(request.getRemoteAddr()));
        if (!decision.allowed()) {
            throw new RateLimitExceededException(decision.retryAfterSeconds());
        }
        return true;
    }
}
