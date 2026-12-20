package io.kosh.ratelimit;

import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = "kosh.rate-limits.auth-per-minute=3")
class AuthRateLimitIT extends IntegrationTest {

    @Test
    void passwordGuessingIsSlowedDownPerIp() {
        Map<String, String> guess = Map.of("email", "victim@example.com", "password", "guess-number-x");
        for (int i = 0; i < 3; i++) assertThat(api.post("/v1/auth/login", null, guess).status()).isEqualTo(401);
        assertThat(api.post("/v1/auth/login", null, guess).status()).isEqualTo(429);
    }
}
