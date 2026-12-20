# 0008: Publish events with a transactional outbox

**Status:** Accepted

## Context
Other systems need to know when a payment succeeds or a payout bounces. The naive way is to
write to Postgres, then send to Kafka. If the app dies between the two, or Kafka is down, the
database and the events disagree: a payment with no event, or an event for a payment that
rolled back.

## Decision
- Business code writes the event into an `outbox_events` table **in the same transaction** as
  the change (`Events.record`, `Propagation.MANDATORY`). The change and its event commit together
  or not at all.
- `OutboxRelay` polls every second, claims up to 100 rows with `FOR UPDATE SKIP LOCKED`, sends them,
  waits for Kafka to acknowledge every one (`acks=all`, idempotent producer), then marks them sent.
- Messages are keyed by merchant id, so one merchant's events keep their order within a partition.
- Kafka is optional. Without it, events are still recorded and readable at `GET /v1/events`, which
  is how the free deployment works.

## Consequences
- **At-least-once delivery.** If the app dies after Kafka accepted a batch but before the rows are
  marked, the batch is sent again. Every event carries a unique `id`, so consumers de-duplicate.
- **Tested both ways:** `KafkaOutboxIT` publishes to an in-process Kafka and reads the event back;
  `OutboxIT` makes the publisher fail ("kill Kafka"), checks nothing is lost, then lets it recover
  and checks every event is delivered.
- Events arrive up to about a second late. Fine for notifications and analytics; nothing in Kosh
  needs them synchronously.
- The relay holds a transaction open while Kafka acknowledges (up to 15 s). Batches are small, and
  `SKIP LOCKED` lets other instances carry on with other rows meanwhile.
