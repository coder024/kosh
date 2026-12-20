# Architecture decision records

Short notes on the decisions that shape Kosh: what we chose, what we rejected, and why.
Read them before changing the area they cover; add a new one when you make a decision of the same weight.

| # | Decision |
|---|---|
| [0001](0001-double-entry-ledger.md) | Record all money movement in a double-entry ledger |
| [0002](0002-idempotency-keys.md) | Make payment creation safe to retry with idempotency keys |
| [0003](0003-money-as-integer-minor-units.md) | Store money as integer minor units, never floats |
| [0004](0004-row-locks-in-id-order.md) | Lock ledger accounts with row locks, in id order |
| [0005](0005-invariants-in-the-database.md) | Enforce ledger invariants in Postgres, not only in Java |
| [0006](0006-stateless-jwt-auth.md) | Stateless JWT auth with roles; API keys later |
| [0007](0007-website-in-the-same-service.md) | Serve the website from the same service |
| [0008](0008-transactional-outbox.md) | Publish events with a transactional outbox |
| [0009](0009-payouts.md) | Payouts pay the current balance, through a two-step ledger |
| [0010](0010-refund-math.md) | Refunds reverse the split in proportion, computed cumulatively |
| [0011](0011-seller-advances.md) | Seller advances: rule-based limit, funded from the platform's own money |
| [0012](0012-reconciliation.md) | Reconcile by reference, nightly and on demand |
| [0013](0013-api-keys-and-rate-limits.md) | API keys and rate limits |
| [0014](0014-feature-flags.md) | Feature flags with deterministic percentage rollouts |
| [0015](0015-dashboard-assistant.md) | The dashboard assistant answers from the ledger and hands investigations to Munim |
