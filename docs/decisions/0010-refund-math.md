# 0010: Refunds reverse the split in proportion, computed cumulatively

**Status:** Accepted

## Context
A ₹10.00 payment at 15% splits into ₹8.50 for the seller and ₹1.50 commission. Refund it in three
parts of ₹3.33, ₹3.33 and ₹3.34. Rounding each part on its own gives commission reversals of
0.49 + 0.49 + 0.50 = ₹1.48, not ₹1.50: two paise vanish.

## Decision
For each part (settlement amount, commission), compute **how much should have been reversed in
total after this refund**, rounded down, and subtract **how much was reversed before it**:

    part = floor(total * refundedAfter / amount) - floor(total * refundedBefore / amount)

When the payment is fully refunded, `refundedAfter = amount`, so the reversals add up exactly to the
original numbers, whatever sequence of partial refunds got there. `RefundIT` checks the 333/333/334 case.

## Other rules
- Refunds lock the payment row, so two concurrent refunds can't both see the same "remaining" amount.
- If the seller has already been paid out and their balance can't cover their share, the refund is
  refused (`REFUND_EXCEEDS_SELLER_BALANCE`) rather than pushing the seller negative. A production
  system would instead create a receivable from the seller and net it against future payouts.
- Refunds of USD payments settled in INR reverse the INR side at the original rate, so the
  marketplace never carries the exchange-rate risk of a refund.
