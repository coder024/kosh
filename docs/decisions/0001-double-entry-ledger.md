# 0001: Record all money movement in a double-entry ledger

**Status:** Accepted

## Context
A marketplace collects money from customers, owes part of it to sellers and keeps a commission.
The obvious design is a `balance` column per seller that we add to and subtract from. That design
cannot answer "where did this ₹850 come from?", and a single bug silently creates or destroys money.

## Decision
Every movement of money is a **journal entry** made of two or more **postings** (debits and
credits). For every entry, total debits equal total credits, per currency.

A payment of ₹1,000 with 15% commission:

| Account | Debit | Credit |
|---|---|---|
| CUSTOMER_FUNDS (asset) | 1,000 | |
| SELLER_PAYABLE (liability) | | 850 |
| PLATFORM_REVENUE (revenue) | | 150 |

Each account also stores its current balance, updated in the same transaction as its postings,
and every posting stores `balance_after`, so a statement is one indexed query.

## Consequences
- Money cannot be created or destroyed by accident: an unbalanced entry is rejected (see 0005).
- Every balance can be rebuilt from postings, which is how reconciliation (Week 2) works.
- A trial balance (`GET /v1/ledger/trial-balance`) proves the books are consistent at any time.
- Cost: every payment writes 1 entry + 2 to 3 postings + 2 to 3 account updates instead of 1 row.
  That is the standard trade every payments company makes.
