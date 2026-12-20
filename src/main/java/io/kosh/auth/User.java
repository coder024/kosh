package io.kosh.auth;

import io.kosh.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
public class User extends BaseEntity {

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected User() {}

    public User(String email, String passwordHash, Role role, UUID merchantId) {
        super(UUID.randomUUID());
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.merchantId = merchantId;
        this.createdAt = Instant.now();
    }

    void changePassword(String newHash) {
        this.passwordHash = newHash;
    }

    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
    public UUID getMerchantId() { return merchantId; }
}
