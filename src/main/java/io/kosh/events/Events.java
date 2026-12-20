package io.kosh.events;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Records a business event in the outbox table, in the SAME transaction as the change it
 * describes. If the payment commits, its event commits; if it rolls back, there is no event.
 * A separate relay publishes outbox rows to Kafka. See docs/decisions/0008-transactional-outbox.md.
 */
@Component
public class Events {

    static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcTemplate jdbc;

    public Events(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID merchantId, String type, UUID aggregateId, Map<String, Object> data) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("id", eventId.toString());
        envelope.put("type", type);
        envelope.put("merchantId", merchantId.toString());
        envelope.put("aggregateId", aggregateId.toString());
        envelope.put("createdAt", Instant.now().toString());
        envelope.put("data", data);
        jdbc.update("""
                INSERT INTO outbox_events (event_id, merchant_id, event_type, aggregate_id, payload)
                VALUES (?, ?, ?, ?, ?)
                """, eventId, merchantId, type, aggregateId, JSON.writeValueAsString(envelope));
    }
}
