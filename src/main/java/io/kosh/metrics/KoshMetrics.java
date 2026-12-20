package io.kosh.metrics;

import io.kosh.events.OutboxRelay;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Business metrics for Prometheus / Grafana. HTTP latency per endpoint comes free from
 * Spring (http_server_requests_seconds); these add what an on-call engineer asks first.
 */
@Component
public class KoshMetrics {

    private final MeterRegistry registry;

    public KoshMetrics(MeterRegistry registry, OutboxRelay relay) {
        this.registry = registry;
        Gauge.builder("kosh.outbox.backlog", relay, OutboxRelay::backlog)
                .description("Events recorded but not yet delivered to the publisher")
                .register(registry);
    }

    public void paymentCreated(String currency, boolean converted) {
        registry.counter("kosh.payments", "currency", currency, "fx", String.valueOf(converted)).increment();
    }

    public void paymentReplayed() {
        registry.counter("kosh.payments.replayed").increment();
    }

    public void refundCreated(String currency) {
        registry.counter("kosh.refunds", "currency", currency).increment();
    }

    public void payoutSettled(String status) {
        registry.counter("kosh.payouts.settled", "status", status).increment();
    }

    public void advanceDisbursed(String currency) {
        registry.counter("kosh.advances.disbursed", "currency", currency).increment();
    }
}
