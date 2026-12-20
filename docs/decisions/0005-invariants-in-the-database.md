# 0005: Enforce ledger invariants in Postgres, not only in Java

**Status:** Accepted

## Context
Java checks every entry before writing it. But code is not the only thing that writes to a
database: migrations, admin scripts and late-night manual fixes do too.

## Decision
Postgres enforces the rules itself (see `V1__init.sql`):

| Rule | How |
|---|---|
| Every entry balances per currency | `CONSTRAINT TRIGGER ... DEFERRABLE INITIALLY DEFERRED`, checked at COMMIT, so postings can be inserted one by one inside a transaction |
| Postings and journal entries are append-only | `BEFORE UPDATE OR DELETE` triggers that raise. Mistakes are fixed with reversing entries, like real accounting |
| Balances never go negative (unless allowed) | `CHECK (allow_negative OR balance >= 0)` |
| Payment splits add up | `CHECK (commission_amount + seller_amount = amount)` |
| Amounts are positive | `CHECK (amount > 0)` |

## Consequences
- `LedgerInvariantIT` writes raw SQL to prove an unbalanced entry and an edit to a posting are both refused.
- A small cost per commit for the deferred trigger (one indexed aggregate per posting).
- The append-only triggers also block test cleanup by `DELETE`; tests use unique data instead.
