package io.kosh.payment;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentIT extends IntegrationTest {

    private static Map<String, Object> payment(UUID sellerId, long amount) {
        Map<String, Object> body = new HashMap<>();
        body.put("sellerId", sellerId.toString());
        body.put("amount", amount);
        body.put("currency", "INR");
        body.put("description", "Maths class, 1 hour");
        return body;
    }

    @Test
    void paymentIsSplitBetweenSellerAndPlatform() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Asha (Maths tutor)");

        Api.Response r = pay(m, "order-1", payment(tutor, 100_000)); // ₹1000.00
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.header("Idempotent-Replayed")).isEqualTo("false");
        assertThat(r.body().get("commissionAmount").asLong()).isEqualTo(15_000);
        assertThat(r.body().get("sellerAmount").asLong()).isEqualTo(85_000);

        assertThat(balance(m, "CUSTOMER_FUNDS", "INR")).isEqualTo(100_000);
        assertThat(balance(m, "PLATFORM_REVENUE", "INR")).isEqualTo(15_000);
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(85_000);

        Api.Response tb = api.get("/v1/ledger/trial-balance", m.token());
        assertThat(tb.body().get(0).get("balanced").asBoolean()).isTrue();
    }

    @Test
    void retryWithSameKeyReturnsOriginalPaymentAndChargesOnce() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Ravi");

        Api.Response first = pay(m, "retry-key", payment(tutor, 50_000));
        Api.Response retry = pay(m, "retry-key", payment(tutor, 50_000));

        assertThat(retry.status()).isEqualTo(201);
        assertThat(retry.header("Idempotent-Replayed")).isEqualTo("true");
        assertThat(retry.body().get("id").asString()).isEqualTo(first.body().get("id").asString());
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(42_500);  // charged once, not twice
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Meera");

        pay(m, "key-x", payment(tutor, 50_000));
        Api.Response r = pay(m, "key-x", payment(tutor, 60_000));

        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void failedRequestFreesTheKeyForACorrectedRetry() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Kabir");

        Map<String, Object> bad = payment(tutor, 50_000);
        bad.put("currency", "EUR");
        assertThat(pay(m, "fix-me", bad).body().get("code").asString()).isEqualTo("UNSUPPORTED_CURRENCY");

        // Same key, different (now valid) body: allowed, because the failed attempt was released
        assertThat(pay(m, "fix-me", payment(tutor, 50_000)).status()).isEqualTo(201);
    }

    @Test
    void sameKeyIsIndependentPerMerchant() {
        MerchantSession a = signupMerchant();
        MerchantSession b = signupMerchant();
        assertThat(pay(a, "shared-key", payment(createSeller(a, "A1"), 1000)).status()).isEqualTo(201);
        Api.Response r = pay(b, "shared-key", payment(createSeller(b, "B1"), 1000));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.header("Idempotent-Replayed")).isEqualTo("false");
    }

    @Test
    void missingIdempotencyKeyIsRejected() {
        MerchantSession m = signupMerchant();
        Api.Response r = api.post("/v1/payments", m.token(), payment(createSeller(m, "X"), 1000));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.body().get("code").asString()).isEqualTo("MISSING_HEADER");
    }

    @Test
    void invalidAmountsAreRejected() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Y");
        assertThat(pay(m, "neg", payment(tutor, -5)).status()).isEqualTo(400);
        assertThat(pay(m, "zero", payment(tutor, 0)).status()).isEqualTo(400);
        assertThat(pay(m, "huge", payment(tutor, 100_000_001L)).body().get("code").asString())
                .isEqualTo("AMOUNT_TOO_LARGE");
    }

    @Test
    void merchantsCannotSeeOrPayEachOthersSellers() {
        MerchantSession a = signupMerchant();
        MerchantSession b = signupMerchant();
        UUID aSeller = createSeller(a, "A's tutor");

        Api.Response r = pay(b, "steal", payment(aSeller, 1000));
        assertThat(r.status()).isEqualTo(404);
        assertThat(api.get("/v1/sellers/" + aSeller, b.token()).status()).isEqualTo(404);

        UUID aPayment = UUID.fromString(pay(a, "mine", payment(aSeller, 1000)).body().get("id").asString());
        assertThat(api.get("/v1/payments/" + aPayment, b.token()).status()).isEqualTo(404);
    }

    @Test
    void accountStatementShowsRunningBalance() {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Statement");
        pay(m, "s1", payment(tutor, 10_000));
        pay(m, "s2", payment(tutor, 20_000));

        String accountId = api.get("/v1/sellers/" + tutor, m.token()).body().get("balances").get(0)
                .get("accountId").asString();
        Api.Response statement = api.get("/v1/accounts/" + accountId + "/postings", m.token());
        var items = statement.body().get("items");
        assertThat(items.size()).isEqualTo(2);
        assertThat(items.get(0).get("balanceAfter").asLong()).isEqualTo(25_500); // newest first
        assertThat(items.get(1).get("balanceAfter").asLong()).isEqualTo(8_500);
    }
}
