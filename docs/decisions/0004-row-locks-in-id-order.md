# 0004: Lock ledger accounts with row locks, in id order

**Status:** Accepted

## Context
Two payments to the same seller at the same moment both read balance 0, both add 850, and both
write 850. One payment's money disappears: a **lost update**.

Every payment also touches the merchant's CUSTOMER_FUNDS and PLATFORM_REVENUE accounts, so those
are **hot accounts**: every concurrent payment for a merchant fights over them.

## Options
1. **Optimistic locking only** (`@Version`, retry on conflict). Cheap when conflicts are rare.
   On hot accounts nearly every concurrent payment conflicts, retries pile up, and latency explodes.
2. **Pessimistic row locks** (`SELECT ... FOR UPDATE`). Writers queue on the row instead of
   failing and retrying.
3. **No stored balance on house accounts**; compute from postings. Removes contention but makes
   balance reads expensive. A later optimisation if needed.

## Decision
Option 2. `LedgerService.post` locks **all** accounts an entry touches in **one query, ordered by
id**. Because every writer takes locks in the same order, two entries can never hold one lock each
and wait for the other, so there are no deadlocks. `@Version` stays as a safety net.

## A bug the tests caught
The first version loaded the accounts normally (to find their ids) and then locked them. Under
50 concurrent payments, Hibernate threw `StaleObjectStateException`: the persistence context held
an older copy of the account than the locked row. The fix: look up account **ids** only
(projection queries), so the first time an account entity is loaded is under the lock.
`PaymentConcurrencyIT` guards against this coming back.

## Consequences
- 50 concurrent payments to one seller: exact final balances, no retries, no deadlocks.
- Throughput per merchant is bounded by how fast one transaction holds the hot-account locks.
  Fine for small marketplaces; the k6 load test in Week 3 will put a number on it.
