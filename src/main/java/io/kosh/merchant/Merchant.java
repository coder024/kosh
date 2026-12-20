package io.kosh.merchant;

import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A marketplace using Kosh (for example, TutorHub). */
@Entity
@Table(name = "merchants")
public class Merchant extends BaseEntity {

    public static final int DEFAULT_COMMISSION_BPS = 1500; // 15%

    @Column(nullable = false)
    private String name;

    @Column(name = "commission_bps", nullable = false)
    private int commissionBps;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Merchant() {}

    public Merchant(String name, int commissionBps) {
        super(UUID.randomUUID());
        this.name = name;
        this.commissionBps = commissionBps;
        this.createdAt = Instant.now();
    }

    public String getName() { return name; }
    public int getCommissionBps() { return commissionBps; }
    public Instant getCreatedAt() { return createdAt; }
}
