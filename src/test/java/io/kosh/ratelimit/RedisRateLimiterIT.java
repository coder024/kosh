package io.kosh.ratelimit;

import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.net.Socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Runs against a real Redis on localhost:6379 (CI starts one); skipped if none is running. */
@TestPropertySource(properties = {"kosh.redis.enabled=true", "kosh.rate-limits.api-per-minute=4"})
class RedisRateLimiterIT extends IntegrationTest {

    @Autowired RateLimiter limiter;

    @BeforeAll
    static void redisAvailable() {
        boolean up;
        try (Socket s = new Socket("localhost", 6379)) { up = true; } catch (Exception e) { up = false; }
        assumeTrue(up, "Redis not running on localhost:6379");
    }

    @Test
    void usesRedisAndEnforcesTheLimitAcrossCalls() {
        assertThat(limiter.name()).isEqualTo("redis");
        MerchantSession m = signupMerchant();
        for (int i = 0; i < 4; i++) assertThat(api.get("/v1/sellers", m.token()).status()).isEqualTo(200);
        assertThat(api.get("/v1/sellers", m.token()).status()).isEqualTo(429);
    }

    @Test
    void bucketRefillsOverTime() throws Exception {
        String key = "test:" + System.nanoTime();
        for (int i = 0; i < 60; i++) limiter.tryConsume(key, 60);  // drain a 60/min bucket
        assertThat(limiter.tryConsume(key, 60).allowed()).isFalse();
        Thread.sleep(1_100);                                         // 1 token per second
        assertThat(limiter.tryConsume(key, 60).allowed()).isTrue();
    }
}
