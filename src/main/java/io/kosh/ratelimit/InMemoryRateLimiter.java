package io.kosh.ratelimit;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Buckets in this JVM. Correct for a single instance; with several instances each one would
 * allow the full rate, which is why Redis is used when it is configured.
 */
public class InMemoryRateLimiter implements RateLimiter {

    private static final class Bucket {
        double tokens;
        long lastNanos;
    }

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    @Override
    public Decision tryConsume(String key, int perMinute) {
        Bucket b = buckets.computeIfAbsent(key + "|" + perMinute, k -> {
            Bucket nb = new Bucket();
            nb.tokens = perMinute;
            nb.lastNanos = System.nanoTime();
            return nb;
        });
        synchronized (b) {
            long now = System.nanoTime();
            double perNano = perMinute / 60e9;
            b.tokens = Math.min(perMinute, b.tokens + (now - b.lastNanos) * perNano);
            b.lastNanos = now;
            if (b.tokens >= 1) {
                b.tokens -= 1;
                return new Decision(true, (long) b.tokens, 0);
            }
            return new Decision(false, 0, (long) Math.ceil((1 - b.tokens) / perNano / 1e9));
        }
    }

    @Override
    public String name() {
        return "in-memory";
    }
}
