package io.kosh.events;

import io.kosh.common.KoshProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Configuration
public class PublisherConfig {

    private static final Logger log = LoggerFactory.getLogger(PublisherConfig.class);

    /** kosh.kafka.enabled=true: publish to Kafka, keyed by merchant so one merchant's events stay in order. */
    @Configuration
    @ConditionalOnProperty(name = "kosh.kafka.enabled", havingValue = "true")
    static class Kafka {

        @Bean
        NewTopic koshEventsTopic(KoshProperties props) {
            return new NewTopic(props.kafka().topic(), 3, (short) 1);
        }

        @Bean
        EventPublisher kafkaEventPublisher(KafkaTemplate<String, String> kafka, KoshProperties props) {
            String topic = props.kafka().topic();
            return new EventPublisher() {
                @Override
                public void publish(List<OutboxEvent> batch) throws Exception {
                    List<CompletableFuture<SendResult<String, String>>> acks = new ArrayList<>(batch.size());
                    for (OutboxEvent e : batch) {
                        acks.add(kafka.send(topic, e.merchantId().toString(), e.payload()));
                    }
                    // Only report success once Kafka has acknowledged every event (acks=all).
                    CompletableFuture.allOf(acks.toArray(CompletableFuture[]::new)).get(15, TimeUnit.SECONDS);
                }

                @Override
                public String name() {
                    return "kafka:" + topic;
                }
            };
        }
    }

    /** No broker configured: events stay readable at GET /v1/events and are marked delivered. */
    @Bean
    @ConditionalOnMissingBean(EventPublisher.class)
    EventPublisher feedOnlyEventPublisher() {
        return new EventPublisher() {
            @Override
            public void publish(List<OutboxEvent> batch) {
                log.debug("{} events recorded (no broker configured; available at /v1/events)", batch.size());
            }

            @Override
            public String name() {
                return "feed-only";
            }
        };
    }
}
