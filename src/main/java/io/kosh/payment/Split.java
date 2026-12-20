package io.kosh.payment;

/**
 * How one payment divides between the platform and the seller.
 * Commission is rounded DOWN to the minor unit, so the seller never loses a paisa to rounding,
 * and commission + sellerShare always equals the amount exactly.
 */
public record Split(long commission, long sellerShare) {

    public static Split of(long amount, int commissionBps) {
        if (amount <= 0) throw new IllegalArgumentException("amount must be positive");
        if (commissionBps < 0 || commissionBps > 10_000) throw new IllegalArgumentException("bps out of range");
        long commission = Math.multiplyExact(amount, (long) commissionBps) / 10_000;
        return new Split(commission, amount - commission);
    }
}
