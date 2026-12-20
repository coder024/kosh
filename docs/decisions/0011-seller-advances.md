# 0011: Seller advances: a rule-based limit, funded from the platform's own money

**Status:** Accepted

## Decision
- **Limit by rule, not by model:** a seller can borrow up to 2x their average monthly earnings on the
  platform over the last 90 days, net of refunds, with at most one open advance. Explainable to the
  seller and to an auditor.
- **Flat fee (3%), repaid from payouts:** each payout holds back 20% for the advance, capped at what's
  still owed. This is the shape of Razorpay Capital / Stripe Capital style products.
- **Lifecycle:** APPLIED → APPROVED → DISBURSED → REPAID, or APPLIED → REJECTED. Approval and
  disbursement are separate steps, so a credit analyst (or Munim's document check) can review first.
- **Funded from the marketplace's own money only.** Customer funds in the bank belong partly to
  sellers. Disbursement is refused unless
  `money at the bank - everything owed to sellers - payouts in transit >= amount`.
  Without this rule an advance could spend money that is due to other sellers, and a later payout
  would bounce for lack of funds. `AdvanceIT` covers it.

## Ledger
    disburse:  DEBIT SELLER_ADVANCE (amount+fee) / CREDIT CUSTOMER_FUNDS (amount) / CREDIT ADVANCE_FEE_REVENUE (fee)
    repay:     part of a payout credits SELLER_ADVANCE instead of PAYOUTS_IN_TRANSIT

The fee is recognised when the advance is disbursed (simple accrual); a real lender would
recognise it as it's earned.
