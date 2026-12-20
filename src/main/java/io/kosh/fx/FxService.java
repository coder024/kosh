package io.kosh.fx;

import io.kosh.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Exchange rates stored as integers: rate * 1,000,000. 85.12 INR per USD is 85120000.
 * Conversion rounds DOWN to the minor unit, like commission.
 */
@Service
public class FxService {

    public static final long MICROS = 1_000_000L;

    private final JdbcTemplate jdbc;

    public FxService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Rate(String base, String quote, long rateMicros, Instant updatedAt) {}

    public long rateMicros(String base, String quote) {
        List<Long> r = jdbc.queryForList("SELECT rate_micros FROM exchange_rates WHERE base = ? AND quote = ?",
                Long.class, base, quote);
        if (r.isEmpty()) {
            throw ApiException.unprocessable("FX_RATE_UNAVAILABLE", "No exchange rate from " + base + " to " + quote);
        }
        return r.getFirst();
    }

    public static long convert(long amountMinor, long rateMicros) {
        return Math.multiplyExact(amountMinor, rateMicros) / MICROS;
    }

    public List<Rate> all() {
        return jdbc.query("SELECT base, quote, rate_micros, updated_at FROM exchange_rates ORDER BY base, quote",
                (rs, i) -> new Rate(rs.getString(1), rs.getString(2), rs.getLong(3),
                        rs.getTimestamp(4).toInstant()));
    }

    public void set(String base, String quote, long rateMicros) {
        jdbc.update("""
                INSERT INTO exchange_rates (base, quote, rate_micros, updated_at) VALUES (?, ?, ?, now())
                ON CONFLICT (base, quote) DO UPDATE SET rate_micros = EXCLUDED.rate_micros, updated_at = now()
                """, base, quote, rateMicros);
    }
}
