package io.kosh.ratelimit;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {"kosh.rate-limits.api-per-minute=5", "kosh.rate-limits.auth-per-minute=1000000"})
class RateLimitIT extends IntegrationTest {

    @Test
    void sixthRequestInAMinuteIsRejectedWithRetryAfter() {
        MerchantSession m = signupMerchant();
        for (int i = 0; i < 5; i++) {
            Api.Response ok = api.get("/v1/sellers", m.token());
            assertThat(ok.status()).isEqualTo(200);
            assertThat(ok.header("RateLimit-Limit")).isEqualTo("5");
        }
        Api.Response limited = api.get("/v1/sellers", m.token());
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.body().get("code").asString()).isEqualTo("RATE_LIMITED");
        assertThat(Integer.parseInt(limited.header("Retry-After"))).isBetween(1, 60);
    }

    @Test
    void eachMerchantHasItsOwnBucket() {
        MerchantSession a = signupMerchant();
        MerchantSession b = signupMerchant();
        for (int i = 0; i < 6; i++) api.get("/v1/sellers", a.token());
        assertThat(api.get("/v1/sellers", a.token()).status()).isEqualTo(429);
        assertThat(api.get("/v1/sellers", b.token()).status()).isEqualTo(200);
    }

    @Test
    void websiteIsNeverRateLimited() {
        for (int i = 0; i < 20; i++) assertThat(api.get("/actuator/health", null).status()).isEqualTo(200);
    }
}
