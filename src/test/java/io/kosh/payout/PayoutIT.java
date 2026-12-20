package io.kosh.payout;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PayoutIT extends IntegrationTest {

    @Autowired PayoutService payouts;
    @Autowired JdbcTemplate jdbc;

    @Test
    void payoutMovesMoneyToTransitThenOutOfTheBank() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Asha");
        payOk(m, tutor, 100_000);

        Api.Response r = api.post("/v1/payouts", m.token(), Map.of("sellerId", tutor.toString()));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("status").asString()).isEqualTo("PROCESSING");
        assertThat(r.body().get("netAmount").asLong()).isEqualTo(85_000);
        assertThat(sellerBalance(m, tutor, "INR")).isZero();
        assertThat(balance(m, "PAYOUTS_IN_TRANSIT", "INR")).isEqualTo(85_000);

        payouts.settleDue();

        String id = r.body().get("id").asString();
        assertThat(api.get("/v1/payouts/" + id, m.token()).body().get("status").asString()).isEqualTo("PAID");
        assertThat(balance(m, "PAYOUTS_IN_TRANSIT", "INR")).isZero();
        assertThat(balance(m, "CUSTOMER_FUNDS", "INR")).isEqualTo(15_000);  // only the commission is left
        assertBooksBalance(m);
    }

    @Test
    void bouncedPayoutGivesTheSellerTheirBalanceBack() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Closed account", "fail-closed-1");
        payOk(m, tutor, 20_000);
        api.post("/v1/payouts", m.token(), Map.of("sellerId", tutor.toString()));

        payouts.settleDue();

        var list = api.get("/v1/payouts?sellerId=" + tutor, m.token()).body().get("items");
        assertThat(list.get(0).get("status").asString()).isEqualTo("FAILED");
        assertThat(list.get(0).get("failureReason").asString()).contains("closed");
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(17_000);
        assertThat(balance(m, "CUSTOMER_FUNDS", "INR")).isEqualTo(20_000);
        assertBooksBalance(m);
    }

    @Test
    void runningPayoutsTwiceNeverPaysTwice() {
        MerchantSession m = signupMerchant();
        UUID a = createSeller(m, "A");
        UUID b = createSeller(m, "B");
        payOk(m, a, 50_000);
        payOk(m, b, 30_000);

        assertThat(api.post("/v1/payouts/run", m.token(), Map.of()).body().size()).isEqualTo(2);
        assertThat(api.post("/v1/payouts/run", m.token(), Map.of()).body().size()).isZero();
        Api.Response again = api.post("/v1/payouts", m.token(), Map.of("sellerId", a.toString()));
        assertThat(again.body().get("code").asString()).isEqualTo("NOTHING_TO_PAY_OUT");
    }

    @Test
    void sellersBelowTheMinimumWaitForTheNextRun() {
        MerchantSession m = signupMerchant();
        UUID small = createSeller(m, "Small");
        payOk(m, small, 5_000);  // owed ₹42.50, below the ₹100 default minimum
        assertThat(api.post("/v1/payouts/run", m.token(), Map.of()).body().size()).isZero();
        assertThat(sellerBalance(m, small, "INR")).isEqualTo(4_250);
    }

    @Test
    void dueScheduleRunsAndMovesToTheNextDay() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Scheduled");
        payOk(m, tutor, 40_000);
        Api.Response s = api.put("/v1/payout-schedule", m.token(), Map.of("frequency", "DAILY", "minimumAmount", 10_000));
        assertThat(s.body().get("frequency").asString()).isEqualTo("DAILY");

        jdbc.update("UPDATE payout_schedules SET next_run_at = now() - interval '1 minute' WHERE merchant_id = ?", m.merchantId());
        payouts.runDueSchedules();

        assertThat(sellerBalance(m, tutor, "INR")).isZero();
        var payout = api.get("/v1/payouts?sellerId=" + tutor, m.token()).body().get("items").get(0);
        assertThat(payout.get("trigger").asString()).isEqualTo("SCHEDULED");
        var after = api.get("/v1/payout-schedule", m.token()).body();
        assertThat(after.get("lastRunAt").isNull()).isFalse();
    }

    @Test
    void manualScheduleNeverRunsOnItsOwn() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Manual");
        payOk(m, tutor, 40_000);
        api.put("/v1/payout-schedule", m.token(), Map.of("frequency", "MANUAL", "minimumAmount", 10_000));
        payouts.runDueSchedules();
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(34_000);
    }
}
