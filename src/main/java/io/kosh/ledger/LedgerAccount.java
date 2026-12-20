package io.kosh.ledger;

import io.kosh.common.ApiException;
import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ledger_accounts")
public class LedgerAccount extends BaseEntity {

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "seller_id", updatable = false)
    private UUID sellerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AccountType type;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "normal_side", nullable = false, updatable = false)
    private Direction normalSide;

    /** Balance on the account's normal side, in minor units. Always >= 0 unless allowNegative. */
    @Column(nullable = false)
    private long balance;

    @Column(name = "allow_negative", nullable = false)
    private boolean allowNegative;

    /** Safety net: even though writers take row locks, a stale write still fails loudly. */
    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerAccount() {}

    private LedgerAccount(UUID merchantId, UUID sellerId, AccountType type, String currency) {
        super(UUID.randomUUID());
        this.merchantId = merchantId;
        this.sellerId = sellerId;
        this.type = type;
        this.currency = currency;
        this.normalSide = type.normalSide();
        this.allowNegative = type.allowNegative();
        this.createdAt = Instant.now();
    }

    public static LedgerAccount house(UUID merchantId, AccountType type, String currency) {
        if (type.perSeller()) {
            throw new IllegalArgumentException(type + " needs a seller");
        }
        return new LedgerAccount(merchantId, null, type, currency);
    }

    public static LedgerAccount forSeller(UUID merchantId, UUID sellerId, AccountType type, String currency) {
        if (!type.perSeller()) {
            throw new IllegalArgumentException(type + " is not a seller account");
        }
        return new LedgerAccount(merchantId, sellerId, type, currency);
    }

    /** Applies one posting and returns the new balance. */
    long apply(Direction direction, long amount) {
        long delta = direction == normalSide ? amount : -amount;
        long next = Math.addExact(balance, delta);
        if (next < 0 && !allowNegative) {
            throw ApiException.unprocessable("INSUFFICIENT_FUNDS",
                    "Not enough balance in " + type + " (" + currency + ")");
        }
        this.balance = next;
        return next;
    }

    public UUID getMerchantId() { return merchantId; }
    public UUID getSellerId() { return sellerId; }
    public AccountType getType() { return type; }
    public String getCurrency() { return currency; }
    public Direction getNormalSide() { return normalSide; }
    public long getBalance() { return balance; }
    public Instant getCreatedAt() { return createdAt; }
}
