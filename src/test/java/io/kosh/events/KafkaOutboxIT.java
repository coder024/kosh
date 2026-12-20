package io.kosh.events;

import io.kosh.support.IntegrationTest;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The real thing: outbox rows published to an in-process Kafka broker and read back. */
@EmbeddedKafka(partitions = 3, topics = "kosh.events", bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@TestPropertySource(properties = "kosh.kafka.enabled=true")
class KafkaOutboxIT extends IntegrationTest {

    @Autowired OutboxRelay relay;
    @Autowired EmbeddedKafkaBroker broker;

    @Test
    void paymentEventReachesKafkaKeyedByMerchant() {
        assertThat(relay.publisherName()).isEqualTo("kafka:kosh.events");
        MerchantSession m = signupMerchant();
        UUID payment = payOk(m, createSeller(m, "Kafka"), 10_000);
        while (relay.relayOnce() > 0) { /* drain */ }

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of("kosh.events"));
            List<ConsumerRecord<String, String>> mine = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 20_000;
            while (mine.isEmpty() && System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if (r.key().equals(m.merchantId().toString())) mine.add(r);
                });
            }
            assertThat(mine).isNotEmpty();
            assertThat(mine.getFirst().value()).contains("payment.succeeded").contains(payment.toString());
        }
    }
}
