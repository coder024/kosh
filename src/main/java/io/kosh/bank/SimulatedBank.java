package io.kosh.bank;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Stands in for the merchant's real bank account. Money arriving from customers and leaving
 * for sellers shows up here as statement lines, which reconciliation compares with the ledger.
 * In production this would be a bank API or the bank's daily statement file.
 */
@Component
public class SimulatedBank {

    private final JdbcTemplate jdbc;

    public SimulatedBank(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Line(LocalDate valueDate, String reference, String direction, long amount, String currency,
                       String description) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public void credit(UUID merchantId, long amount, String currency, String reference, String description) {
        insert(merchantId, "CREDIT", amount, currency, reference, description);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void debit(UUID merchantId, long amount, String currency, String reference, String description) {
        insert(merchantId, "DEBIT", amount, currency, reference, description);
    }

    private void insert(UUID merchantId, String direction, long amount, String currency, String reference, String description) {
        jdbc.update("""
                INSERT INTO bank_transactions (merchant_id, direction, amount, currency, reference, description, value_date)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, merchantId, direction, amount, currency, reference, description, today());
    }

    public List<Line> statement(UUID merchantId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT value_date, reference, direction, amount, currency, description
                  FROM bank_transactions
                 WHERE merchant_id = ? AND value_date BETWEEN ? AND ?
                 ORDER BY value_date, id
                """, (rs, i) -> new Line(rs.getObject(1, LocalDate.class), rs.getString(2), rs.getString(3),
                rs.getLong(4), rs.getString(5), rs.getString(6)), merchantId, from, to);
    }

    public static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }
}
