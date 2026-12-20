# 0009: Payouts pay the current balance, through a two-step ledger

**Status:** Accepted

## Decision
1. **A payout always pays the seller's balance as it is right now**, read under a row lock, never
   an amount computed earlier. So running payouts twice, or a retry after a timeout, finds nothing
   left to pay the second time. No separate idempotency mechanism is needed.
2. **Two ledger steps**, because banks confirm later:
   - sent: `DEBIT SELLER_PAYABLE / CREDIT PAYOUTS_IN_TRANSIT` (+ `CREDIT SELLER_ADVANCE` for any repayment)
   - bank confirms: `DEBIT PAYOUTS_IN_TRANSIT / CREDIT CUSTOMER_FUNDS`
   - bank rejects: `DEBIT PAYOUTS_IN_TRANSIT / CREDIT SELLER_PAYABLE` (the seller is owed again)
3. **Schedules live in the database** (`payout_schedules.next_run_at`). A job claims due schedules with
   `FOR UPDATE SKIP LOCKED` and moves `next_run_at` forward in the same transaction, so several
   instances never run the same schedule, and a restart loses nothing: unpaid balances simply wait
   in `SELLER_PAYABLE` for the next run.
4. Each seller is paid in **its own transaction**, so one failure doesn't block the rest.

## The simulated bank
Kosh talks to a `SimulatedBank` instead of a real one. Payouts settle a few seconds after sending;
sellers whose `externalRef` starts with `fail-` have a "closed account", so their payouts bounce.
This makes the failure path easy to demo and test (`PayoutIT`).

## Consequences
- A payout can't be "partly sent": it's one balanced entry or nothing.
- Money in transit is visible as its own account, which is what a finance team asks first when a
  seller says "where's my money?"
