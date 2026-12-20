package io.kosh.apikey;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyIT extends IntegrationTest {

    private String newKey(MerchantSession m) {
        Api.Response r = api.post("/v1/api-keys", m.token(), Map.of("name", "TutorHub backend"));
        assertThat(r.status()).isEqualTo(201);
        String secret = r.body().get("secret").asString();
        assertThat(secret).startsWith("sk_test_").hasSize(40);
        assertThat(r.body().get("key").get("prefix").asString()).isEqualTo(secret.substring(0, 12));
        return secret;
    }

    @Test
    void keyWorksAsBearerTokenAndAsHeader() {
        MerchantSession m = signupMerchant();
        String key = newKey(m);
        UUID seller = createSeller(m, "Via key");

        Api.Response me = api.get("/v1/me", key);
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body().get("authenticatedWith").asString()).isEqualTo("api_key");
        assertThat(me.body().get("merchant").get("id").asString()).isEqualTo(m.merchantId().toString());

        Api.Response p = api.post("/v1/payments", null, Map.of("sellerId", seller.toString(), "amount", 1000, "currency", "INR"),
                Map.of("X-Api-Key", key, "Idempotency-Key", "k1"));
        assertThat(p.status()).isEqualTo(201);
    }

    @Test
    void keyCannotManageKeys() {
        MerchantSession m = signupMerchant();
        String key = newKey(m);
        Api.Response r = api.post("/v1/api-keys", key, Map.of("name", "sneaky"));
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.body().get("code").asString()).isEqualTo("LOGIN_REQUIRED");
    }

    @Test
    void revokedOrWrongKeysAreRejected() {
        MerchantSession m = signupMerchant();
        String key = newKey(m);
        String id = api.get("/v1/api-keys", m.token()).body().get(0).get("id").asString();
        assertThat(api.delete("/v1/api-keys/" + id, m.token()).body().get("revokedAt").isNull()).isFalse();

        Api.Response r = api.get("/v1/me", key);
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.body().get("code").asString()).isEqualTo("INVALID_API_KEY");
        assertThat(api.get("/v1/me", "sk_test_not-a-real-key").status()).isEqualTo(401);
    }

    @Test
    void keySeesOnlyItsOwnMerchant() {
        MerchantSession a = signupMerchant();
        MerchantSession b = signupMerchant();
        UUID bSeller = createSeller(b, "B only");
        assertThat(api.get("/v1/sellers/" + bSeller, newKey(a)).status()).isEqualTo(404);
    }

    @Test
    void keyCannotReachStaffEndpoints() {
        MerchantSession m = signupMerchant();
        assertThat(api.get("/v1/ops/flags", newKey(m)).status()).isEqualTo(403);
    }
}
