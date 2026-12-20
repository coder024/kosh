package io.kosh.seller;

import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Someone the marketplace pays out to: a tutor, a plumber, a shop. */
@Entity
@Table(name = "sellers")
public class Seller extends BaseEntity {

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(nullable = false)
    private String name;

    private String email;

    @Column(name = "external_ref")
    private String externalRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Seller() {}

    public Seller(UUID merchantId, String name, String email, String externalRef) {
        super(UUID.randomUUID());
        this.merchantId = merchantId;
        this.name = name;
        this.email = email;
        this.externalRef = externalRef;
        this.createdAt = Instant.now();
    }

    public UUID getMerchantId() { return merchantId; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getExternalRef() { return externalRef; }
    public Instant getCreatedAt() { return createdAt; }
}
