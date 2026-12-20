package io.kosh.flags;

import io.kosh.common.ApiException;
import io.kosh.common.Hashing;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Feature flags with percentage rollouts. A merchant is IN a rollout when
 *   sha256(flagKey + ":" + merchantId) mod 100  <  rolloutPercent
 * so the same merchant always gets the same answer, and raising 10% to 20% keeps the
 * first 10% in. Merchants on the allow-list are always in. Every change is recorded, which
 * is how Munim's on-call copilot can say "errors started right after fx_settlement went to 50%".
 */
@Service
public class FeatureFlags {

    private static final long CACHE_MILLIS = 5_000;

    private final JdbcTemplate jdbc;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public FeatureFlags(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Flag(String key, String description, boolean enabled, int rolloutPercent, Set<UUID> allowMerchants,
                       Instant updatedAt, String updatedBy) {}

    private record Cached(Flag flag, long at) {}

    public boolean isEnabled(String key, UUID merchantId) {
        Flag f = cached(key);
        if (f == null || !f.enabled()) return false;
        return f.allowMerchants().contains(merchantId) || bucket(key, merchantId) < f.rolloutPercent();
    }

    /** Throws 403 FEATURE_NOT_ENABLED unless the flag is on for this merchant. */
    public void require(String key, UUID merchantId) {
        if (!isEnabled(key, merchantId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FEATURE_NOT_ENABLED", "The " + key + " feature is not enabled for your account");
        }
    }

    static int bucket(String key, UUID merchantId) {
        String h = Hashing.sha256Hex(key + ":" + merchantId);
        return (int) (Long.parseLong(h.substring(0, 12), 16) % 100);
    }

    public List<Flag> all() {
        return jdbc.query("SELECT key, description, enabled, rollout_percent, allow_merchants, updated_at, updated_by FROM feature_flags ORDER BY key",
                (rs, i) -> map(rs));
    }

    public Map<String, Boolean> forMerchant(UUID merchantId) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (Flag f : all()) out.put(f.key(), isEnabled(f.key(), merchantId));
        return out;
    }

    @Transactional
    public Flag update(String key, Boolean enabled, Integer rolloutPercent, Set<UUID> allowMerchants, String by) {
        Flag before = find(key);
        if (before == null) throw ApiException.notFound("Flag");
        boolean en = enabled != null ? enabled : before.enabled();
        int pct = rolloutPercent != null ? rolloutPercent : before.rolloutPercent();
        Set<UUID> allow = allowMerchants != null ? allowMerchants : before.allowMerchants();
        jdbc.update("""
                UPDATE feature_flags SET enabled = ?, rollout_percent = ?, allow_merchants = ?::uuid[], updated_at = now(), updated_by = ?
                 WHERE key = ?
                """, en, pct, "{" + allow.stream().map(UUID::toString).collect(Collectors.joining(",")) + "}", by, key);
        jdbc.update("INSERT INTO flag_changes (flag_key, before, after, changed_by) VALUES (?, ?, ?, ?)",
                key, describe(before.enabled(), before.rolloutPercent(), before.allowMerchants()), describe(en, pct, allow), by);
        cache.remove(key);
        return find(key);
    }

    public record Change(String flagKey, String before, String after, String changedBy, Instant changedAt) {}

    public List<Change> changesSince(Instant since) {
        return jdbc.query("""
                SELECT flag_key, before, after, changed_by, changed_at FROM flag_changes
                 WHERE changed_at >= ? ORDER BY changed_at DESC LIMIT 200
                """, (rs, i) -> new Change(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getTimestamp(5).toInstant()), java.sql.Timestamp.from(since));
    }

    private static String describe(boolean enabled, int pct, Set<UUID> allow) {
        return (enabled ? "on" : "off") + ", " + pct + "% rollout" + (allow.isEmpty() ? "" : ", " + allow.size() + " allow-listed");
    }

    private Flag cached(String key) {
        Cached c = cache.get(key);
        long now = System.currentTimeMillis();
        if (c == null || now - c.at() > CACHE_MILLIS) {
            Flag f = find(key);
            c = new Cached(f, now);
            cache.put(key, c);
        }
        return c.flag();
    }

    private Flag find(String key) {
        List<Flag> r = jdbc.query("SELECT key, description, enabled, rollout_percent, allow_merchants, updated_at, updated_by FROM feature_flags WHERE key = ?",
                (rs, i) -> map(rs), key);
        return r.isEmpty() ? null : r.getFirst();
    }

    private static Flag map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Array arr = rs.getArray(5);
        Set<UUID> allow = arr == null ? Set.of() : Arrays.stream((Object[]) arr.getArray()).map(o -> (UUID) o).collect(Collectors.toSet());
        return new Flag(rs.getString(1), rs.getString(2), rs.getBoolean(3), rs.getInt(4), allow,
                rs.getTimestamp(6).toInstant(), rs.getString(7));
    }
}
