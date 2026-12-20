# 0003: Store money as integer minor units, never floats

**Status:** Accepted

## Context
`0.1 + 0.2 != 0.3` in floating point. Rounding errors in money compound into reconciliation breaks.

## Decision
- All amounts are `long` in Java and `BIGINT` in Postgres, in the currency's minor unit
  (₹1,000.00 = `100000` paise). The API takes and returns minor units too, as Stripe and Razorpay do.
- Arithmetic uses `Math.addExact` / `Math.multiplyExact`, which throw on overflow instead of wrapping.
- Commission is rounded **down** to the minor unit, and the seller gets `amount - commission`.
  The two always add up exactly to the amount, and rounding never takes money from the seller.

## Consequences
- No rounding drift anywhere in the system.
- Currencies with 0 or 3 decimal places (JPY, KWD) need a per-currency exponent when we support
  them. Today only INR and USD (both 2 decimals) are allowed.
