package io.kosh.auth;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MeAndAccessIT extends IntegrationTest {

    @Test
    void meReturnsUserAndMerchant() {
        MerchantSession m = signupMerchant();
        Api.Response r = api.get("/v1/me", m.token());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("role").asString()).isEqualTo("MERCHANT");
        assertThat(r.body().get("merchant").get("id").asString()).isEqualTo(m.merchantId().toString());
        assertThat(r.body().get("merchant").get("commissionBps").asInt()).isEqualTo(1500);
    }

    @Test
    void adminMeHasNoMerchant() {
        String token = api.post("/v1/auth/login", null, Map.of("email", ADMIN_EMAIL, "password", ADMIN_PASSWORD))
                .body().get("accessToken").asString();
        Api.Response r = api.get("/v1/me", token);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("merchant").isNull()).isTrue();
    }

    @Test
    void unknownApiPathsAreNotRewrittenToTheWebsite() {
        assertThat(api.get("/v1/does-not-exist", null).status()).isEqualTo(401);
        MerchantSession m = signupMerchant();
        assertThat(api.get("/v1/does-not-exist", m.token()).status()).isEqualTo(404);
    }

    @Test
    void actuatorMetricsAreStaffOnly() {
        assertThat(api.get("/actuator/health", null).status()).isEqualTo(200);
        assertThat(api.get("/actuator/metrics", null).status()).isEqualTo(401);
        assertThat(api.get("/actuator/metrics", signupMerchant().token()).status()).isEqualTo(403);
    }

    @Test
    void missingStaticFileIs404() {
        assertThat(api.get("/assets/nope.js", null).status()).isEqualTo(404);
    }
}
