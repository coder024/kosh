package io.kosh.payment;

/**
 * How much of the settlement amount, commission and seller share a refund reverses.
 *
 * Each part is computed CUMULATIVELY: "how much should be reversed in total after this
 * refund" minus "how much was reversed before it", each rounded down. Rounding each refund
 * on its own would drift: three refunds of a third would never add back to the whole.
 * This way any sequence of partial refunds that adds up to the full amount reverses
 * exactly the full settlement, commission and seller share.
 */
public record RefundMath(long settled, long commission, long seller) {

    public static RefundMath of(Payment p, long refundAmount) {
        long before = p.getRefundedAmount();
        long after = Math.addExact(before, refundAmount);
        long settled = share(p.getSettledAmount(), after, p.getAmount()) - share(p.getSettledAmount(), before, p.getAmount());
        long commission = share(p.getCommissionAmount(), after, p.getAmount()) - share(p.getCommissionAmount(), before, p.getAmount());
        return new RefundMath(settled, commission, settled - commission);
    }

    static long share(long total, long refunded, long amount) {
        return Math.multiplyExact(total, refunded) / amount;
    }
}
