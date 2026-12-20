package io.kosh.payout;

import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payouts")
public class Payout extends BaseEntity {

    @Column(name = "merchant_id", nullable = false, updatable = false) private UUID merchantId;
    @Column(name = "seller_id", nullable = false, updatable = false) private UUID sellerId;
    @Column(nullable = false, updatable = false) private String currency;
    @Column(name = "gross_amount", nullable = false, updatable = false) private long grossAmount;
    @Column(name = "advance_repayment", nullable = false, updatable = false) private long advanceRepayment;
    @Column(name = "net_amount", nullable = false, updatable = false) private long netAmount;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private PayoutStatus status;
    @Column(nullable = false, updatable = false) private String trigger;
    @Column(name = "bank_reference", updatable = false) private String bankReference;
    @Column(name = "failure_reason") private String failureReason;
    @Column(name = "advance_id", updatable = false) private UUID advanceId;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "settled_at") private Instant settledAt;

    protected Payout() {}

    Payout(UUID merchantId, UUID sellerId, String currency, long gross, long repayment, String trigger,
           String bankReference, UUID advanceId) {
        super(UUID.randomUUID());
        this.merchantId = merchantId;
        this.sellerId = sellerId;
        this.currency = currency;
        this.grossAmount = gross;
        this.advanceRepayment = repayment;
        this.netAmount = gross - repayment;
        this.trigger = trigger;
        this.advanceId = advanceId;
        this.createdAt = Instant.now();
        if (netAmount == 0) {
            this.status = PayoutStatus.PAID;   // nothing to send: all of it went to the advance
            this.settledAt = createdAt;
        } else {
            this.status = PayoutStatus.PROCESSING;
            this.bankReference = bankReference;
        }
    }

    void markPaid() {
        status = PayoutStatus.PAID;
        settledAt = Instant.now();
    }

    void markFailed(String reason) {
        status = PayoutStatus.FAILED;
        failureReason = reason;
        settledAt = Instant.now();
    }

    public UUID getMerchantId() { return merchantId; }
    public UUID getSellerId() { return sellerId; }
    public String getCurrency() { return currency; }
    public long getGrossAmount() { return grossAmount; }
    public long getAdvanceRepayment() { return advanceRepayment; }
    public long getNetAmount() { return netAmount; }
    public PayoutStatus getStatus() { return status; }
    public String getTrigger() { return trigger; }
    public String getBankReference() { return bankReference; }
    public String getFailureReason() { return failureReason; }
    public UUID getAdvanceId() { return advanceId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getSettledAt() { return settledAt; }
}
