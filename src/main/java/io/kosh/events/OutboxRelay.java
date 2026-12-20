package io.kosh.events;

import io.kosh.common.KoshProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Moves outbox rows to the publisher, oldest first. Delivery is at-least-once: if the app
 * dies after Kafka accepted a batch but before the rows are marked, the batch is sent again,
 * so consumers de-duplicate on the event id.
 *
 * FOR UPDATE SKIP LOCKED lets several Kosh instances run the relay without sending the
 * same row twice at the same time.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final EventPublisher publisher;
    private final KoshProperties props;
    private volatile String lastError;

    public OutboxRelay(JdbcTemplate jdbc, PlatformTransactionManager txManager, EventPublisher publisher,
                       KoshProperties props) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.publisher = publisher;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "${kosh.outbox.poll-ms:1000}", initialDelay = 2000)
    void scheduled() {
        if (props.jobs().enabled()) relayOnce();
    }

    /** Publishes one batch. Returns how many events were delivered (0 if the publisher failed). */
    public int relayOnce() {
        try {
            Integer sent = tx.execute(status -> {
                List<OutboxEvent> batch = jdbc.query("""
                        SELECT id, event_id, merchant_id, event_type, payload
                          FROM outbox_events
                         WHERE published_at IS NULL
                         ORDER BY id
                         LIMIT ?
                           FOR UPDATE SKIP LOCKED
                        """, (rs, i) -> new OutboxEvent(rs.getLong(1), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)), props.outbox().batchSize());
                if (batch.isEmpty()) return 0;
                try {
                    publisher.publish(batch);
                } catch (Exception e) {
                    throw new PublishFailed(e);
                }
                jdbc.update("UPDATE outbox_events SET published_at = now() WHERE id = ANY(?)",
                        (Object) batch.stream().map(OutboxEvent::id).toArray(Long[]::new));
                return batch.size();
            });
            lastError = null;
            return sent == null ? 0 : sent;
        } catch (PublishFailed e) {
            // Rows stay unpublished and are retried on the next poll. Nothing is lost.
            lastError = e.getCause().getClass().getSimpleName() + ": " + e.getCause().getMessage();
            log.warn("Outbox publish to {} failed, will retry: {}", publisher.name(), lastError);
            return 0;
        }
    }

    public long backlog() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE published_at IS NULL", Long.class);
        return n == null ? 0 : n;
    }

    public String publisherName() {
        return publisher.name();
    }

    public String lastError() {
        return lastError;
    }

    private static final class PublishFailed extends RuntimeException {
        PublishFailed(Exception cause) {
            super(cause);
        }
    }
}
