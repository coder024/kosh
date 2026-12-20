# 0002: Make payment creation safe to retry with idempotency keys

**Status:** Accepted

## Context
Networks fail after the server has done the work but before the client sees the response.
The client cannot tell "failed" from "succeeded but the reply was lost", so it retries.
Without protection, the retry charges the customer twice.

## Decision
`POST /v1/payments` requires an `Idempotency-Key` header. Keys are scoped per merchant.

1. **Claim** the key in its own short transaction: `INSERT ... ON CONFLICT DO NOTHING` with status
   `IN_PROGRESS` and a SHA-256 hash of the request body.
2. **Do the work** in the main transaction. Marking the key `COMPLETED` (with the payment id)
   happens **in that same transaction**, so "payment exists" and "key completed" commit together
   or not at all.
3. On a repeat:
   - same body, `COMPLETED` → return the original payment, header `Idempotent-Replayed: true`
   - same body, `IN_PROGRESS` → `409 REQUEST_IN_PROGRESS` (client retries shortly)
   - different body → `422 IDEMPOTENCY_KEY_REUSED`
4. If the work fails (bad currency, unknown seller), the key is **released** so the client can fix
   the request and retry with the same key.
5. If the server dies mid-request, the claim stays `IN_PROGRESS`. After 60 seconds it is treated
   as abandoned and the next request may take it over.

## Alternatives considered
- **Unique constraint on `payments(merchant_id, idempotency_key)` only.** Simpler, but cannot tell
  a retry from a reused key with a different body, and a second concurrent request gets a raw
  constraint error instead of a clear answer.
- **Redis `SETNX`.** Fast, but the key and the payment live in different systems and can disagree
  after a crash. Postgres gives us one atomic commit.

## Consequences
- Tested: 20 concurrent requests with one key create exactly one payment (`PaymentConcurrencyIT`).
- A replay returns the payment's *current* state, not a byte-for-byte copy of the first response.
  Good enough while payments are immutable; revisit when refunds change payment status.
