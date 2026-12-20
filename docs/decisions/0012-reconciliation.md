# 0012: Reconcile by reference, nightly and on demand

**Status:** Accepted

## Decision
Every money movement Kosh makes carries a bank reference (`PAY_<id>`, `RFD_<id>`, `ADV_<id>`, the
payout's `KOSH…` reference). Reconciliation lists what Kosh expects the bank to show for a date range
and matches it against the bank statement **by reference**:

| Result | Meaning |
|---|---|
| matched | same reference, direction, amount and currency |
| AMOUNT_MISMATCH | same reference, different amount (or direction/currency) |
| MISSING_IN_BANK | Kosh recorded it; the bank doesn't show it |
| UNEXPECTED_IN_BANK | on the statement, but Kosh has no record (or it appears twice) |

- The matcher (`Reconciler`) is a pure function with unit tests; storage and scheduling are separate.
- It runs every night at 02:30 UTC for the previous day, and on demand against the bank feed or an
  uploaded CSV statement.
- For demos, the bank feed can be tampered with (`simulateErrors`): one line removed, one amount off
  by ₹1, one unknown transfer added.

## Consequences
Matching by reference is exact and cheap. Real bank statements sometimes truncate or reformat
references; a production version would add fuzzy matching (amount + date window) as a second pass.
