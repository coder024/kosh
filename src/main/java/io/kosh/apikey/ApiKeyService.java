package io.kosh.apikey;

import io.kosh.common.ApiException;
import io.kosh.common.Hashing;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Long-lived secret keys for server-to-server calls ("sk_test_..."). Only a SHA-256 hash is
 * stored, like a password; the key is shown once when created. A key acts as its merchant
 * with the MERCHANT role. It cannot create or revoke keys: that needs a dashboard login.
 */
@Service
public class ApiKeyService {

    public static final String PREFIX = "sk_test_";
    private static final String ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;

    public ApiKeyService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ApiKey(UUID id, String name, String prefix, Instant createdAt, Instant lastUsedAt, Instant revokedAt) {}

    public record Created(ApiKey key, String secret) {}

    public record Principal(UUID keyId, UUID merchantId) {}

    public Created create(UUID merchantId, UUID userId, String name) {
        Long active = jdbc.queryForObject("SELECT count(*) FROM api_keys WHERE merchant_id = ? AND revoked_at IS NULL",
                Long.class, merchantId);
        if (active != null && active >= 10) {
            throw ApiException.unprocessable("TOO_MANY_KEYS", "Revoke an unused key first (at most 10 active keys)");
        }
        StringBuilder sb = new StringBuilder(PREFIX);
        for (int i = 0; i < 32; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        String secret = sb.toString();
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO api_keys (id, merchant_id, name, prefix, key_hash, created_by) VALUES (?, ?, ?, ?, ?, ?)",
                id, merchantId, name, secret.substring(0, 12), Hashing.sha256Hex(secret), userId);
        return new Created(get(merchantId, id), secret);
    }

    public List<ApiKey> list(UUID merchantId) {
        return jdbc.query("""
                SELECT id, name, prefix, created_at, last_used_at, revoked_at FROM api_keys
                 WHERE merchant_id = ? ORDER BY revoked_at NULLS FIRST, created_at DESC
                """, (rs, i) -> map(rs), merchantId);
    }

    public ApiKey revoke(UUID merchantId, UUID id) {
        get(merchantId, id);
        jdbc.update("UPDATE api_keys SET revoked_at = coalesce(revoked_at, now()) WHERE id = ? AND merchant_id = ?", id, merchantId);
        return get(merchantId, id);
    }

    /** Looks a presented key up by its hash. Updates last_used_at at most once a minute. */
    public Optional<Principal> authenticate(String secret) {
        if (secret == null || !secret.startsWith(PREFIX) || secret.length() > 100) return Optional.empty();
        List<Principal> found = jdbc.query("""
                SELECT id, merchant_id FROM api_keys WHERE key_hash = ? AND revoked_at IS NULL
                """, (rs, i) -> new Principal(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), Hashing.sha256Hex(secret));
        if (found.isEmpty()) return Optional.empty();
        jdbc.update("""
                UPDATE api_keys SET last_used_at = now()
                 WHERE id = ? AND (last_used_at IS NULL OR last_used_at < now() - interval '1 minute')
                """, found.getFirst().keyId());
        return Optional.of(found.getFirst());
    }

    private ApiKey get(UUID merchantId, UUID id) {
        List<ApiKey> r = jdbc.query("""
                SELECT id, name, prefix, created_at, last_used_at, revoked_at FROM api_keys WHERE id = ? AND merchant_id = ?
                """, (rs, i) -> map(rs), id, merchantId);
        if (r.isEmpty()) throw ApiException.notFound("API key");
        return r.getFirst();
    }

    private static ApiKey map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ApiKey(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(),
                rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant(),
                rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant());
    }
}
