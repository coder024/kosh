package io.kosh.advance;

import io.kosh.common.ApiException;
import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A working-capital advance to a seller: a fixed fee, repaid automatically by holding back
 * a percentage of each payout. The shape of Razorpay Capital / Stripe Capital style products.
 */
@Entity
@Table(name = "advances")
public class Advance extends BaseEntity {

    @Column(name = "merchant_id", nullable = false, updatable = false) private UUID merchantId;
    @Column(name = "seller_id", nullable = false, updatable = false) private UUID sellerId;
    @Column(nullable = false, updatable = false) private String currency;
    @Column(nullable = false, updatable = false) private long amount;
    @Column(nullable = false, updatable = false) private long fee;
    @Column(name = "repayment_rate_bps", nullable = false, updatable = false) private int repaymentRateBps;
    @Column(nullable = false) private long outstanding;
    @Column(name = "eligible_limit", nullable = false, updatable = false) private long eligibleLimit;
    @Column(name = "declared_monthly_revenue", updatable = false) private Long declaredMonthlyRevenue;
    @Column(updatable = false) private String purpose;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private AdvanceStatus status;
    @Column(name = "decision_note") private String decisionNote;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "decided_at") private Instant decidedAt;
    @Column(name = "disbursed_at") private Instant disbursedAt;
    @Column(name = "repaid_at") private Instant repaidAt;

    protected Advance() {}

    Advance(UUID merchantId, UUID sellerId, String currency, long amount, long fee, int repaymentRateBps,
            long eligibleLimit, Long declaredMonthlyRevenue, String purpose) {
        super(UUID.randomUUID());
        this.merchantId = merchantId;
        this.sellerId = sellerId;
        this.currency = currency;
        this.amount = amount;
        this.fee = fee;
        this.repaymentRateBps = repaymentRateBps;
        this.eligibleLimit = eligibleLimit;
        this.declaredMonthlyRevenue = declaredMonthlyRevenue;
        this.purpose = purpose;
        this.status = AdvanceStatus.APPLIED;
        this.createdAt = Instant.now();
    }

    void approve(String note) {
        require(AdvanceStatus.APPLIED, "approve");
        status = AdvanceStatus.APPROVED;
        decisionNote = note;
        decidedAt = Instant.now();
    }

    void reject(String note) {
        require(AdvanceStatus.APPLIED, "reject");
        status = AdvanceStatus.REJECTED;
        decisionNote = note;
        decidedAt = Instant.now();
    }

    void markDisbursed() {
        require(AdvanceStatus.APPROVED, "disburse");
        status = AdvanceStatus.DISBURSED;
        outstanding = amount + fee;
        disbursedAt = Instant.now();
    }

    /** Applies a repayment; returns true if this cleared the advance. */
    public boolean repay(long repayment) {
        if (status != AdvanceStatus.DISBURSED || repayment <= 0 || repayment > outstanding) {
            throw new IllegalStateException("Invalid repayment " + repayment + " on advance " + getId());
        }
        outstanding -= repayment;
        if (outstanding == 0) {
            status = AdvanceStatus.REPAID;
            repaidAt = Instant.now();
            return true;
        }
        return false;
    }

    /** What the next payout of {@code gross} should hold back: a fixed share, never more than is owed. */
    public long repaymentFrom(long gross) {
        return Math.min(outstanding, Math.multiplyExact(gross, (long) repaymentRateBps) / 10_000);
    }

    private void require(AdvanceStatus expected, String action) {
        if (status != expected) {
            throw ApiException.conflict("INVALID_ADVANCE_STATE", "Cannot " + action + " an advance that is " + status);
        }
    }

    public UUID getMerchantId() { return merchantId; }
    public UUID getSellerId() { return sellerId; }
    public String getCurrency() { return currency; }
    public long getAmount() { return amount; }
    public long getFee() { return fee; }
    public int getRepaymentRateBps() { return repaymentRateBps; }
    public long getOutstanding() { return outstanding; }
    public long getEligibleLimit() { return eligibleLimit; }
    public Long getDeclaredMonthlyRevenue() { return declaredMonthlyRevenue; }
    public String getPurpose() { return purpose; }
    public AdvanceStatus getStatus() { return status; }
    public String getDecisionNote() { return decisionNote; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDecidedAt() { return decidedAt; }
    public Instant getDisbursedAt() { return disbursedAt; }
    public Instant getRepaidAt() { return repaidAt; }
}
