package io.kosh.flags;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FeatureFlagIT extends IntegrationTest {

    private String admin() {
        return api.post("/v1/auth/login", null, Map.of("email", ADMIN_EMAIL, "password", ADMIN_PASSWORD))
                .body().get("accessToken").asString();
    }

    @Test
    void turningAFlagOffBlocksTheFeatureAndTheChangeIsRecorded() {
        String admin = admin();
        MerchantSession m = signupMerchant();
        UUID seller = createSeller(m, "FX");
        Map<String, Object> usdToInr = Map.of("sellerId", seller.toString(), "amount", 1000, "currency", "USD", "settlementCurrency", "INR");
        try {
            api.put("/v1/ops/flags/fx_settlement", admin, Map.of("enabled", false));
            Api.Response r = pay(m, "ff-1", usdToInr);
            assertThat(r.status()).isEqualTo(403);
            assertThat(r.body().get("code").asString()).isEqualTo("FEATURE_NOT_ENABLED");
            assertThat(api.get("/v1/features", m.token()).body().get("fx_settlement").asBoolean()).isFalse();

            // Pilot: on for this one merchant only
            api.put("/v1/ops/flags/fx_settlement", admin, Map.of("enabled", true, "rolloutPercent", 0,
                    "allowMerchants", List.of(m.merchantId().toString())));
            assertThat(pay(m, "ff-2", usdToInr).status()).isEqualTo(201);

            var changes = api.get("/v1/ops/changes", admin).body();
            assertThat(changes.toString()).contains("fx_settlement").contains("FLAG").contains("DEPLOY");
        } finally {
            api.put("/v1/ops/flags/fx_settlement", admin, Map.of("enabled", true, "rolloutPercent", 100, "allowMerchants", List.of()));
        }
    }

    @Test
    void merchantsCannotChangeFlags() {
        MerchantSession m = signupMerchant();
        assertThat(api.put("/v1/ops/flags/fx_settlement", m.token(), Map.of("enabled", false)).status()).isEqualTo(403);
    }

    @Test
    void prometheusEndpointIsStaffOnlyAndHasBusinessMetrics() {
        MerchantSession m = signupMerchant();
        payOk(m, createSeller(m, "Metrics"), 1_000);
        assertThat(api.get("/actuator/prometheus", null).status()).isEqualTo(401);
        assertThat(api.get("/actuator/prometheus", m.token()).status()).isEqualTo(403);
        Api.Response r = api.getText("/actuator/prometheus", admin());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text()).contains("kosh_payments_total").contains("kosh_outbox_backlog");
    }
}
