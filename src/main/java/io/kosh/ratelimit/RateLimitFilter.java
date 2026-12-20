package io.kosh.ratelimit;

import io.kosh.auth.CurrentUser;
import io.kosh.common.KoshProperties;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Applies two limits to /v1:
 *   - sign-up, login and password reset: per client IP (stops password guessing)
 *   - everything else: per merchant, whether they use an API key or a dashboard login
 * Adds RateLimit-Limit / RateLimit-Remaining headers, and Retry-After on 429.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final KoshProperties props;
    private final MeterRegistry metrics;

    public RateLimitFilter(RateLimiter limiter, KoshProperties props, MeterRegistry metrics) {
        this.limiter = limiter;
        this.props = props;
        this.metrics = metrics;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !req.getRequestURI().startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String key;
        int perMinute;
        if (req.getRequestURI().startsWith("/v1/auth/")) {
            key = "ip:" + req.getRemoteAddr();
            perMinute = props.rateLimits().authPerMinute();
        } else {
            key = CurrentUser.rateLimitSubject(SecurityContextHolder.getContext().getAuthentication());
            perMinute = props.rateLimits().apiPerMinute();
            if (key == null) {           // not signed in: security will answer 401 anyway
                chain.doFilter(req, res);
                return;
            }
        }
        RateLimiter.Decision d = limiter.tryConsume(key, perMinute);
        res.setHeader("RateLimit-Limit", String.valueOf(perMinute));
        if (d.remaining() >= 0) res.setHeader("RateLimit-Remaining", String.valueOf(d.remaining()));
        if (!d.allowed()) {
            metrics.counter("kosh.ratelimit.rejected", "scope", key.startsWith("ip:") ? "auth" : "api").increment();
            res.setStatus(429);
            res.setHeader("Retry-After", String.valueOf(Math.max(1, d.retryAfterSeconds())));
            res.setContentType("application/problem+json");
            res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
                    + "\"detail\":\"Rate limit of " + perMinute + " requests per minute exceeded\",\"code\":\"RATE_LIMITED\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
