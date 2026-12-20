package io.kosh.payment;

import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refunds")
public class Refund extends BaseEntity {

    @Column(name = "merchant_id", nullable = false, updatable = false) private UUID merchantId;
    @Column(name = "payment_id", nullable = false, updatable = false) private UUID paymentId;
    @Column(nullable = false, updatable = false) private long amount;
    @Column(nullable = false, updatable = false) private String currency;
    @Column(name = "settled_amount", nullable = false, updatable = false) private long settledAmount;
    @Column(name = "seller_reversal", nullable = false, updatable = false) private long sellerReversal;
    @Column(name = "commission_reversal", nullable = false, updatable = false) private long commissionReversal;
    @Column(updatable = false) private String reason;
    @Column(name = "idempotency_key", updatable = false) private String idempotencyKey;
    @Column(name = "journal_entry_id", nullable = false, updatable = false) private UUID journalEntryId;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    protected Refund() {}

    Refund(UUID id, Payment p, long amount, long settledAmount, long sellerReversal, long commissionReversal,
           String reason, String idempotencyKey, UUID journalEntryId) {
        super(id);
        this.merchantId = p.getMerchantId();
        this.paymentId = p.getId();
        this.amount = amount;
        this.currency = p.getCurrency();
        this.settledAmount = settledAmount;
        this.sellerReversal = sellerReversal;
        this.commissionReversal = commissionReversal;
        this.reason = reason;
        this.idempotencyKey = idempotencyKey;
        this.journalEntryId = journalEntryId;
        this.createdAt = Instant.now();
    }

    public UUID getMerchantId() { return merchantId; }
    public UUID getPaymentId() { return paymentId; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public long getSettledAmount() { return settledAmount; }
    public long getSellerReversal() { return sellerReversal; }
    public long getCommissionReversal() { return commissionReversal; }
    public String getReason() { return reason; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getJournalEntryId() { return journalEntryId; }
    public Instant getCreatedAt() { return createdAt; }
}
