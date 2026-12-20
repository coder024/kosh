package io.kosh.payment;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import io.kosh.payout.PayoutService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RefundIT extends IntegrationTest {

    @Autowired PayoutService payouts;

    @Test
    void fullRefundReversesTheWholeSplit() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Asha");
        UUID payment = payOk(m, tutor, 100_000);

        Api.Response r = refund(m, payment, "r1", null);
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("refund").get("sellerReversal").asLong()).isEqualTo(85_000);
        assertThat(r.body().get("refund").get("commissionReversal").asLong()).isEqualTo(15_000);
        assertThat(r.body().get("payment").get("status").asString()).isEqualTo("REFUNDED");

        assertThat(sellerBalance(m, tutor, "INR")).isZero();
        assertThat(balance(m, "PLATFORM_REVENUE", "INR")).isZero();
        assertThat(balance(m, "CUSTOMER_FUNDS", "INR")).isZero();
        assertBooksBalance(m);
    }

    @Test
    void partialRefundsAddUpExactlyWithNoRoundingDrift() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Imran");
        UUID payment = payOk(m, tutor, 1_000);  // commission 150, seller 850

        // 333 + 333 + 334: each rounded on its own, the parts would not add back to 150 / 850
        long sellerReversed = 0, commissionReversed = 0;
        for (long[] step : new long[][]{{333, 0}, {333, 1}, {334, 2}}) {
            Api.Response r = refund(m, payment, "part-" + step[1], (int) step[0]);
            assertThat(r.status()).isEqualTo(201);
            sellerReversed += r.body().get("refund").get("sellerReversal").asLong();
            commissionReversed += r.body().get("refund").get("commissionReversal").asLong();
        }
        assertThat(commissionReversed).isEqualTo(150);
        assertThat(sellerReversed).isEqualTo(850);
        assertThat(sellerBalance(m, tutor, "INR")).isZero();
        assertThat(api.get("/v1/payments/" + payment, m.token()).body().get("status").asString()).isEqualTo("REFUNDED");
        assertBooksBalance(m);
    }

    @Test
    void cannotRefundMoreThanWasPaid() {
        MerchantSession m = signupMerchant();
        UUID payment = payOk(m, createSeller(m, "X"), 10_000);
        assertThat(refund(m, payment, "a", 6_000).status()).isEqualTo(201);
        Api.Response r = refund(m, payment, "b", 6_000);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("REFUND_EXCEEDS_PAYMENT");
        assertThat(refund(m, payment, "c", null).body().get("refund").get("amount").asLong()).isEqualTo(4_000);
        assertThat(refund(m, payment, "d", null).body().get("code").asString()).isEqualTo("ALREADY_REFUNDED");
    }

    @Test
    void refundRetryReturnsTheSameRefund() {
        MerchantSession m = signupMerchant();
        UUID payment = payOk(m, createSeller(m, "Y"), 10_000);
        Api.Response first = refund(m, payment, "same", 1_000);
        Api.Response again = refund(m, payment, "same", 1_000);
        assertThat(again.header("Idempotent-Replayed")).isEqualTo("true");
        assertThat(again.body().get("refund").get("id").asString()).isEqualTo(first.body().get("refund").get("id").asString());
        assertThat(api.get("/v1/payments/" + payment, m.token()).body().get("refundedAmount").asLong()).isEqualTo(1_000);
    }

    @Test
    void refundAfterSellerWasPaidOutIsRefused() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Paid already");
        UUID payment = payOk(m, tutor, 10_000);
        payouts.payOutSeller(m.merchantId(), tutor, "INR");

        Api.Response r = refund(m, payment, "late", null);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("REFUND_EXCEEDS_SELLER_BALANCE");
        // nothing changed
        assertThat(api.get("/v1/payments/" + payment, m.token()).body().get("refundedAmount").asLong()).isZero();
    }

    @Test
    void usdPaymentSettledInInrAndRefunded() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Lakshmi");
        // $100.00 at 85.12 INR/USD = ₹8,512.00
        Api.Response p = pay(m, "fx-1", Map.of("sellerId", tutor.toString(), "amount", 10_000, "currency", "USD",
                "settlementCurrency", "INR"));
        assertThat(p.status()).isEqualTo(201);
        assertThat(p.body().get("settledAmount").asLong()).isEqualTo(851_200);
        assertThat(p.body().get("sellerAmount").asLong()).isEqualTo(723_520);   // 85%
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(723_520);
        assertThat(balance(m, "CUSTOMER_FUNDS", "USD")).isEqualTo(10_000);
        assertBooksBalance(m);

        UUID paymentId = UUID.fromString(p.body().get("id").asString());
        assertThat(refund(m, paymentId, "fx-r", 2_500).status()).isEqualTo(201);  // refund $25
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(723_520 - 180_880);
        assertThat(balance(m, "CUSTOMER_FUNDS", "USD")).isEqualTo(7_500);
        assertBooksBalance(m);
    }

    @Test
    void refundsAreListed() {
        MerchantSession m = signupMerchant();
        UUID payment = payOk(m, createSeller(m, "Z"), 5_000);
        refund(m, payment, "l1", 1_000);
        refund(m, payment, "l2", 1_000);
        assertThat(api.get("/v1/payments/" + payment + "/refunds", m.token()).body().size()).isEqualTo(2);
        assertThat(api.get("/v1/refunds", m.token()).body().get("totalItems").asLong()).isEqualTo(2);
    }
}
