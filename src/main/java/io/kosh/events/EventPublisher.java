package io.kosh.events;

import java.util.List;

/** Where outbox events go. Must throw if any event in the batch was not accepted. */
public interface EventPublisher {
    void publish(List<OutboxEvent> batch) throws Exception;

    String name();
}
