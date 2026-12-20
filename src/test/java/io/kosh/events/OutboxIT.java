package io.kosh.events;

import io.kosh.common.KoshProperties;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxIT extends IntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired KoshProperties props;
    @Autowired OutboxRelay relay;

    @Test
    void paymentWritesAnEventInTheSameTransaction() {
        MerchantSession m = signupMerchant();
        UUID payment = payOk(m, createSeller(m, "E"), 10_000);

        var feed = api.get("/v1/events", m.token()).body();
        var event = feed.get("items").get(0);
        assertThat(event.get("type").asString()).isEqualTo("payment.succeeded");
        assertThat(event.get("event").get("data").get("paymentId").asString()).isEqualTo(payment.toString());
        assertThat(event.get("event").get("data").get("sellerAmount").asLong()).isEqualTo(8_500);
    }

    @Test
    void failedPaymentWritesNoEvent() {
        MerchantSession m = signupMerchant();
        pay(m, "bad", java.util.Map.of("sellerId", UUID.randomUUID().toString(), "amount", 100, "currency", "INR"));
        assertThat(api.get("/v1/events", m.token()).body().get("items").size()).isZero();
    }

    @Test
    void eventsSurviveABrokerOutageAndAreDeliveredOnceItRecovers() {
        MerchantSession m = signupMerchant();
        payOk(m, createSeller(m, "Outage"), 10_000);

        // "Kill Kafka": a publisher that refuses every batch
        List<String> delivered = new ArrayList<>();
        boolean[] brokerUp = {false};
        EventPublisher flaky = new EventPublisher() {
            @Override
            public void publish(List<OutboxEvent> batch) {
                if (!brokerUp[0]) throw new IllegalStateException("broker unavailable");
                batch.forEach(e -> delivered.add(e.type()));
            }

            @Override
            public String name() { return "flaky"; }
        };
        OutboxRelay testRelay = new OutboxRelay(jdbc, txManager, flaky, props);

        assertThat(testRelay.relayOnce()).isZero();
        assertThat(testRelay.lastError()).contains("broker unavailable");
        assertThat(undelivered(m)).isPositive();  // nothing lost, still waiting

        brokerUp[0] = true;
        while (testRelay.relayOnce() > 0) { /* drain */ }
        assertThat(undelivered(m)).isZero();
        assertThat(delivered).contains("payment.succeeded");
        assertThat(testRelay.lastError()).isNull();
    }

    @Test
    void feedPagesWithAfter() {
        MerchantSession m = signupMerchant();
        UUID s = createSeller(m, "Pager");
        payOk(m, s, 1_000);
        payOk(m, s, 2_000);
        var first = api.get("/v1/events?limit=1", m.token()).body();
        long next = first.get("nextAfter").asLong();
        var second = api.get("/v1/events?limit=1&after=" + next, m.token()).body();
        assertThat(second.get("items").get(0).get("sequence").asLong()).isGreaterThan(next);
    }

    private long undelivered(MerchantSession m) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE merchant_id = ? AND published_at IS NULL",
                Long.class, m.merchantId());
    }
}
