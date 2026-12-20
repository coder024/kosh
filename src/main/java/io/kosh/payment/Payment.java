package io.kosh.payment;

import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A customer payment. {@code amount} is what the customer paid, in {@code currency}.
 * The split (commission + seller share) is in {@code settlementCurrency}; when the two
 * currencies differ, {@code settledAmount} is the converted amount at {@code fxRateMicros}.
 */
@Entity
@Table(name = "payments")
public class Payment extends BaseEntity {

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "seller_id", nullable = false, updatable = false)
    private UUID sellerId;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "settlement_currency", nullable = false, updatable = false, length = 3)
    private String settlementCurrency;

    @Column(name = "settled_amount", nullable = false, updatable = false)
    private long settledAmount;

    @Column(name = "fx_rate_micros", updatable = false)
    private Long fxRateMicros;

    @Column(name = "commission_amount", nullable = false, updatable = false)
    private long commissionAmount;

    @Column(name = "seller_amount", nullable = false, updatable = false)
    private long sellerAmount;

    @Column(name = "refunded_amount", nullable = false)
    private long refundedAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    private String description;

    @Column(name = "idempotency_key", updatable = false)
    private String idempotencyKey;

    @Column(name = "journal_entry_id", nullable = false, updatable = false)
    private UUID journalEntryId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Payment() {}

    Payment(UUID id, UUID merchantId, UUID sellerId, long amount, String currency, String settlementCurrency,
            long settledAmount, Long fxRateMicros, Split split, String description, String idempotencyKey,
            UUID journalEntryId) {
        super(id);
        this.merchantId = merchantId;
        this.sellerId = sellerId;
        this.amount = amount;
        this.currency = currency;
        this.settlementCurrency = settlementCurrency;
        this.settledAmount = settledAmount;
        this.fxRateMicros = fxRateMicros;
        this.commissionAmount = split.commission();
        this.sellerAmount = split.sellerShare();
        this.status = PaymentStatus.SUCCEEDED;
        this.description = description;
        this.idempotencyKey = idempotencyKey;
        this.journalEntryId = journalEntryId;
        this.createdAt = Instant.now();
    }

    public long refundable() {
        return amount - refundedAmount;
    }

    void recordRefund(long refund) {
        this.refundedAmount = Math.addExact(refundedAmount, refund);
        this.status = refundedAmount == amount ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
    }

    public UUID getMerchantId() { return merchantId; }
    public UUID getSellerId() { return sellerId; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getSettlementCurrency() { return settlementCurrency; }
    public long getSettledAmount() { return settledAmount; }
    public Long getFxRateMicros() { return fxRateMicros; }
    public long getCommissionAmount() { return commissionAmount; }
    public long getSellerAmount() { return sellerAmount; }
    public long getRefundedAmount() { return refundedAmount; }
    public PaymentStatus getStatus() { return status; }
    public String getDescription() { return description; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getJournalEntryId() { return journalEntryId; }
    public Instant getCreatedAt() { return createdAt; }
}
