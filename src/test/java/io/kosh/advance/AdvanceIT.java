package io.kosh.advance;

import io.kosh.payout.PayoutService;
import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AdvanceIT extends IntegrationTest {

    @Autowired PayoutService payouts;

    private Api.Response apply(MerchantSession m, UUID seller, long amount) {
        Map<String, Object> body = new HashMap<>();
        body.put("sellerId", seller.toString());
        body.put("amount", amount);
        body.put("currency", "INR");
        body.put("declaredMonthlyRevenue", 2_000_000);
        body.put("purpose", "New laptop for online classes");
        return api.post("/v1/advances", m.token(), body);
    }

    @Test
    void sellerWithNoEarningsIsNotEligible() {
        MerchantSession m = signupMerchant();
        UUID seller = createSeller(m, "New tutor");
        var e = api.get("/v1/sellers/" + seller + "/advance-eligibility", m.token()).body();
        assertThat(e.get("limit").asLong()).isZero();
        assertThat(apply(m, seller, 1_000).body().get("code").asString()).isEqualTo("NOT_ELIGIBLE");
    }

    @Test
    void fullLifecycleIsRepaidFromPayouts() {
        MerchantSession m = signupMerchant();
        UUID seller = createSeller(m, "Asha");
        for (int i = 0; i < 6; i++) payOk(m, seller, 200_000);  // earns ₹10,200; commission ₹1,800

        var e = api.get("/v1/sellers/" + seller + "/advance-eligibility", m.token()).body();
        assertThat(e.get("earnings90Days").asLong()).isEqualTo(1_020_000);
        assertThat(e.get("limit").asLong()).isEqualTo(680_000);  // 2 x (10,200 / 3)

        assertThat(apply(m, seller, 700_000).body().get("code").asString()).isEqualTo("AMOUNT_ABOVE_LIMIT");
        Api.Response applied = apply(m, seller, 100_000);
        assertThat(applied.status()).isEqualTo(201);
        assertThat(applied.body().get("fee").asLong()).isEqualTo(3_000);
        String id = applied.body().get("id").asString();
        assertThat(apply(m, seller, 1_000).body().get("code").asString()).isEqualTo("NOT_ELIGIBLE");  // one open advance

        Api.Response early = api.post("/v1/advances/" + id + "/disburse", m.token(), Map.of());
        assertThat(early.body().get("code").asString()).isEqualTo("INVALID_ADVANCE_STATE");

        api.post("/v1/advances/" + id + "/approve", m.token(), Map.of("note", "Documents check out"));
        Api.Response d = api.post("/v1/advances/" + id + "/disburse", m.token(), Map.of());
        assertThat(d.status()).isEqualTo(200);
        assertThat(d.body().get("outstanding").asLong()).isEqualTo(103_000);
        assertThat(accountBalance(m, "SELLER_ADVANCE", "INR", seller)).isEqualTo(103_000);
        assertThat(balance(m, "ADVANCE_FEE_REVENUE", "INR")).isEqualTo(3_000);
        assertBooksBalance(m);

        // Payout of ₹10,200: 20% would be ₹2,040, but only ₹1,030 is owed, so the holdback is capped
        var payout = api.post("/v1/payouts", m.token(), Map.of("sellerId", seller.toString())).body();
        assertThat(payout.get("advanceRepayment").asLong()).isEqualTo(103_000);
        assertThat(payout.get("netAmount").asLong()).isEqualTo(917_000);
        assertThat(api.get("/v1/advances/" + id, m.token()).body().get("status").asString()).isEqualTo("REPAID");
        payouts.settleDue();
        assertBooksBalance(m);
    }

    @Test
    void repaymentIsAShareOfEachPayoutUntilCleared() {
        MerchantSession m = signupMerchant();
        UUID seller = createSeller(m, "Rohan");
        for (int i = 0; i < 6; i++) payOk(m, seller, 200_000);
        String id = apply(m, seller, 600_000).body().get("id").asString();  // owes 618,000 with fee
        api.post("/v1/advances/" + id + "/approve", m.token(), Map.of());
        // platform has earned only ₹1,800, so top it up with more commission-heavy sales from another seller
        UUID other = createSeller(m, "Big seller");
        for (int i = 0; i < 10; i++) pay(m, UUID.randomUUID().toString(), Map.of("sellerId", other.toString(),
                "amount", 1_000_000, "currency", "INR", "commissionBps", 9000));
        assertThat(api.post("/v1/advances/" + id + "/disburse", m.token(), Map.of()).status()).isEqualTo(200);

        var p1 = api.post("/v1/payouts", m.token(), Map.of("sellerId", seller.toString())).body();
        assertThat(p1.get("advanceRepayment").asLong()).isEqualTo(204_000);  // 20% of ₹10,200
        var a = api.get("/v1/advances/" + id, m.token()).body();
        assertThat(a.get("outstanding").asLong()).isEqualTo(414_000);
        assertThat(a.get("status").asString()).isEqualTo("DISBURSED");
        assertBooksBalance(m);
    }

    @Test
    void advancesAreFundedFromPlatformMoneyNotSellersMoney() {
        MerchantSession m = signupMerchant();
        UUID seller = createSeller(m, "Imran");
        for (int i = 0; i < 3; i++) payOk(m, seller, 100_000);  // platform has earned only ₹450
        String id = apply(m, seller, 100_000).body().get("id").asString();
        api.post("/v1/advances/" + id + "/approve", m.token(), Map.of());

        Api.Response d = api.post("/v1/advances/" + id + "/disburse", m.token(), Map.of());
        assertThat(d.status()).isEqualTo(422);
        assertThat(d.body().get("code").asString()).isEqualTo("INSUFFICIENT_PLATFORM_FUNDS");
        assertThat(api.get("/v1/advances/" + id, m.token()).body().get("status").asString()).isEqualTo("APPROVED");
    }

    @Test
    void rejectedAdvanceFreesTheSellerToApplyAgain() {
        MerchantSession m = signupMerchant();
        UUID seller = createSeller(m, "Lakshmi");
        payOk(m, seller, 300_000);
        String id = apply(m, seller, 10_000).body().get("id").asString();
        assertThat(api.post("/v1/advances/" + id + "/reject", m.token(), Map.of("note", "Bank statement mismatch"))
                .body().get("status").asString()).isEqualTo("REJECTED");
        assertThat(apply(m, seller, 10_000).status()).isEqualTo(201);
    }
}
