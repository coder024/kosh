package io.kosh.idempotency;

import io.kosh.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Makes POST requests safe to retry.
 *
 * A client sends an Idempotency-Key header. The first request with that key "claims" it and
 * does the work; the work and the key's completion commit in the same transaction. A retry
 * with the same key and the same body gets the original result back instead of a second
 * charge. See docs/decisions/0002-idempotency-keys.md.
 */
@Service
public class IdempotencyService {

    /** A claim older than this is treated as abandoned (the server died mid-request). */
    static final Duration STALE_AFTER = Duration.ofSeconds(60);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate newTx;

    public IdempotencyService(JdbcTemplate jdbc, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.newTx = new TransactionTemplate(txManager);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public sealed interface Claim {
        /** This request owns the key and should do the work. */
        record Acquired() implements Claim {}
        /** The work was already done; return the original resource. */
        record Replay(UUID resourceId) implements Claim {}
    }

    public Claim claim(UUID merchantId, String key, String requestHash) {
        return newTx.execute(status -> {
            int inserted = jdbc.update("""
                    INSERT INTO idempotency_keys (merchant_id, idem_key, request_hash, status)
                    VALUES (?, ?, ?, 'IN_PROGRESS')
                    ON CONFLICT (merchant_id, idem_key) DO NOTHING
                    """, merchantId, key, requestHash);
            if (inserted == 1) {
                return new Claim.Acquired();
            }

            List<Existing> rows = jdbc.query("""
                    SELECT request_hash, status, resource_id
                      FROM idempotency_keys
                     WHERE merchant_id = ? AND idem_key = ?
                       FOR UPDATE
                    """, (rs, i) -> new Existing(rs.getString(1), rs.getString(2),
                    rs.getObject(3, UUID.class)), merchantId, key);
            if (rows.isEmpty()) {
                // The owner failed and released the key between our INSERT and SELECT. Ask the client to retry.
                throw inProgress();
            }
            Existing existing = rows.getFirst();
            if (!existing.requestHash().equals(requestHash)) {
                throw ApiException.unprocessable("IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used with a different request body");
            }
            if ("COMPLETED".equals(existing.status())) {
                return new Claim.Replay(existing.resourceId());
            }
            int reclaimed = jdbc.update("""
                    UPDATE idempotency_keys SET created_at = now()
                     WHERE merchant_id = ? AND idem_key = ? AND status = 'IN_PROGRESS'
                       AND created_at < now() - make_interval(secs => ?)
                    """, merchantId, key, STALE_AFTER.toSeconds());
            if (reclaimed == 1) {
                return new Claim.Acquired();
            }
            throw inProgress();
        });
    }

    /** Called inside the business transaction, so "key completed" and "payment exists" commit together. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(UUID merchantId, String key, UUID resourceId) {
        int updated = jdbc.update("""
                UPDATE idempotency_keys
                   SET status = 'COMPLETED', resource_id = ?, completed_at = now()
                 WHERE merchant_id = ? AND idem_key = ? AND status = 'IN_PROGRESS'
                """, resourceId, merchantId, key);
        if (updated != 1) {
            throw new IllegalStateException("Idempotency key " + key + " was not in progress");
        }
    }

    /** The work failed: free the key so the client can fix the request and retry with it. */
    public void release(UUID merchantId, String key) {
        newTx.executeWithoutResult(status -> jdbc.update("""
                DELETE FROM idempotency_keys
                 WHERE merchant_id = ? AND idem_key = ? AND status = 'IN_PROGRESS'
                """, merchantId, key));
    }

    private static ApiException inProgress() {
        return ApiException.conflict("REQUEST_IN_PROGRESS",
                "A request with this Idempotency-Key is still being processed; retry shortly");
    }

    private record Existing(String requestHash, String status, UUID resourceId) {}
}
