package io.kosh.events;

import java.util.UUID;

public record OutboxEvent(long id, UUID eventId, UUID merchantId, String type, String payload) {}
