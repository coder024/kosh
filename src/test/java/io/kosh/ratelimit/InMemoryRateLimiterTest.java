package io.kosh.ratelimit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryRateLimiterTest {

    @Test
    void allowsCapacityThenRefuses() {
        InMemoryRateLimiter l = new InMemoryRateLimiter();
        for (int i = 0; i < 10; i++) assertThat(l.tryConsume("k", 10).allowed()).isTrue();
        RateLimiter.Decision d = l.tryConsume("k", 10);
        assertThat(d.allowed()).isFalse();
        assertThat(d.retryAfterSeconds()).isBetween(1L, 6L);
    }
}
