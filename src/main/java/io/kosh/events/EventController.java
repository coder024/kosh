package io.kosh.events;

import io.kosh.auth.CurrentUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

/**
 * Event feed for one merchant, oldest first. Poll with ?after=<last id you saw>.
 * The same events go to Kafka when it is enabled.
 */
@RestController
public class EventController {

    private final JdbcTemplate jdbc;
    private final CurrentUser currentUser;
    private final OutboxRelay relay;

    public EventController(JdbcTemplate jdbc, CurrentUser currentUser, OutboxRelay relay) {
        this.jdbc = jdbc;
        this.currentUser = currentUser;
        this.relay = relay;
    }

    public record EventView(long sequence, String type, JsonNode event, boolean delivered) {}

    public record Feed(List<EventView> items, long nextAfter) {}

    @GetMapping("/v1/events")
    public Feed events(@RequestParam(defaultValue = "0") @Min(0) long after,
                       @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
                       @RequestParam(required = false) String type) {
        UUID merchantId = currentUser.merchantId();
        List<EventView> items = jdbc.query("""
                SELECT id, event_type, payload, published_at IS NOT NULL
                  FROM outbox_events
                 WHERE merchant_id = ? AND id > ? AND (?::text IS NULL OR event_type = ?)
                 ORDER BY id
                 LIMIT ?
                """, (rs, i) -> new EventView(rs.getLong(1), rs.getString(2),
                Events.JSON.readTree(rs.getString(3)), rs.getBoolean(4)), merchantId, after, type, type, limit);
        return new Feed(items, items.isEmpty() ? after : items.getLast().sequence());
    }

    public record RelayStatus(String publisher, long backlog, String lastError) {}

    @GetMapping("/v1/ops/outbox")
    public RelayStatus relayStatus() {
        return new RelayStatus(relay.publisherName(), relay.backlog(), relay.lastError());
    }
}
