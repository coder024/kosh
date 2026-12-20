package io.kosh.payment;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** The bugs that only show up under load: lost updates and double charges. */
class PaymentConcurrencyIT extends IntegrationTest {

    private List<Api.Response> runConcurrently(int n, Callable<Api.Response> call) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(n)) {
            List<Future<Api.Response>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown(); // release every thread at once
            List<Api.Response> results = new ArrayList<>();
            for (Future<Api.Response> f : futures) results.add(f.get());
            return results;
        }
    }

    @Test
    void fiftyConcurrentPaymentsToOneSellerLoseNothing() throws Exception {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Busy tutor");
        int n = 50;

        List<Api.Response> results = runConcurrently(n, () -> pay(m, UUID.randomUUID().toString(), Map.of(
                "sellerId", tutor.toString(), "amount", 10_000, "currency", "INR")));

        assertThat(results).allSatisfy(r -> assertThat(r.status()).isEqualTo(201));
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(n * 8_500L);
        assertThat(balance(m, "PLATFORM_REVENUE", "INR")).isEqualTo(n * 1_500L);
        assertThat(balance(m, "CUSTOMER_FUNDS", "INR")).isEqualTo(n * 10_000L);
    }

    @Test
    void twentyConcurrentRetriesWithOneKeyChargeExactlyOnce() throws Exception {
        MerchantSession m = signupMerchant();
        UUID tutor = createSeller(m, "Retry storm");

        List<Api.Response> results = runConcurrently(20, () -> pay(m, "storm-key", Map.of(
                "sellerId", tutor.toString(), "amount", 10_000, "currency", "INR")));

        // Each retry either gets the payment (201) or is told to retry shortly (409). Never a second charge.
        assertThat(results).allSatisfy(r -> assertThat(r.status()).isIn(201, 409));
        long created = results.stream()
                .filter(r -> r.status() == 201 && "false".equals(r.header("Idempotent-Replayed"))).count();
        assertThat(created).isEqualTo(1);
        assertThat(sellerBalance(m, tutor, "INR")).isEqualTo(8_500);
    }
}
