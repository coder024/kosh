package io.kosh.ratelimit;

/** Token bucket: {@code capacity} requests at once, refilled at {@code perMinute} per minute. */
public interface RateLimiter {

    record Decision(boolean allowed, long remaining, long retryAfterSeconds) {}

    Decision tryConsume(String key, int perMinute);

    String name();
}
