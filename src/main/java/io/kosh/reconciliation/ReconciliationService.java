package io.kosh.reconciliation;

import io.kosh.bank.SimulatedBank;
import io.kosh.common.ApiException;
import io.kosh.common.KoshProperties;
import io.kosh.events.Events;
import io.kosh.reconciliation.Reconciler.BankLine;
import io.kosh.reconciliation.Reconciler.Discrepancy;
import io.kosh.reconciliation.Reconciler.Expected;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    public static final String CSV_HEADER = "date,reference,direction,amount,currency,description";

    private final JdbcTemplate jdbc;
    private final SimulatedBank bank;
    private final Events events;
    private final KoshProperties props;

    public ReconciliationService(JdbcTemplate jdbc, SimulatedBank bank, Events events, KoshProperties props) {
        this.jdbc = jdbc;
        this.bank = bank;
        this.events = events;
        this.props = props;
    }

    public record Run(UUID id, String source, LocalDate from, LocalDate to, int matched, int amountMismatches,
                      int missingInBank, int unexpectedInBank, String status, Instant createdAt,
                      List<Discrepancy> discrepancies) {}

    /** Everything Kosh did that moved money in or out of the bank, between two dates (UTC). */
    List<Expected> expected(UUID merchantId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT 'PAY_' || id, 'PAYMENT', 'CREDIT', amount, currency FROM payments
                 WHERE merchant_id = ? AND (created_at AT TIME ZONE 'UTC')::date BETWEEN ? AND ?
                UNION ALL
                SELECT 'RFD_' || id, 'REFUND', 'DEBIT', amount, currency FROM refunds
                 WHERE merchant_id = ? AND (created_at AT TIME ZONE 'UTC')::date BETWEEN ? AND ?
                UNION ALL
                SELECT bank_reference, 'PAYOUT', 'DEBIT', net_amount, currency FROM payouts
                 WHERE merchant_id = ? AND status = 'PAID' AND net_amount > 0
                   AND (settled_at AT TIME ZONE 'UTC')::date BETWEEN ? AND ?
                UNION ALL
                SELECT 'ADV_' || id, 'ADVANCE', 'DEBIT', amount, currency FROM advances
                 WHERE merchant_id = ? AND disbursed_at IS NOT NULL
                   AND (disbursed_at AT TIME ZONE 'UTC')::date BETWEEN ? AND ?
                """, (rs, i) -> new Expected(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5)),
                merchantId, from, to, merchantId, from, to, merchantId, from, to, merchantId, from, to);
    }

    /**
     * The simulated bank's statement. With simulateErrors the feed is tampered with the way real
     * statements go wrong: one line missing, one amount off by ₹1, one transfer Kosh never made.
     */
    public List<SimulatedBank.Line> bankFeed(UUID merchantId, LocalDate from, LocalDate to, boolean simulateErrors) {
        List<SimulatedBank.Line> lines = new ArrayList<>(bank.statement(merchantId, from, to));
        if (simulateErrors && lines.size() >= 2) {
            lines.removeFirst();
            SimulatedBank.Line l = lines.getFirst();
            lines.set(0, new SimulatedBank.Line(l.valueDate(), l.reference(), l.direction(), l.amount() + 100, l.currency(), l.description()));
            lines.add(new SimulatedBank.Line(to, "NEFT_UNKNOWN_" + to.toString().replace("-", ""), "DEBIT", 50_000, "INR", "Unrecognised transfer"));
        }
        return lines;
    }

    @Transactional
    public Run reconcileWithBankFeed(UUID merchantId, LocalDate from, LocalDate to, boolean simulateErrors, String source) {
        List<BankLine> lines = bankFeed(merchantId, from, to, simulateErrors).stream()
                .map(l -> new BankLine(l.reference(), l.direction(), l.amount(), l.currency())).toList();
        return save(merchantId, source, from, to, Reconciler.reconcile(expected(merchantId, from, to), lines));
    }

    /** Reconcile against a CSV statement in the same format GET /v1/bank/statement.csv produces. */
    @Transactional
    public Run reconcileUpload(UUID merchantId, LocalDate from, LocalDate to, String csv) {
        return save(merchantId, "UPLOAD", from, to, Reconciler.reconcile(expected(merchantId, from, to), parseCsv(csv)));
    }

    static List<BankLine> parseCsv(String csv) {
        List<BankLine> out = new ArrayList<>();
        String[] rows = csv.strip().split("\\R");
        for (int i = 0; i < rows.length; i++) {
            String row = rows[i].strip();
            if (row.isEmpty() || (i == 0 && row.toLowerCase().startsWith("date,"))) continue;
            String[] c = row.split(",", -1);
            if (c.length < 5) {
                throw ApiException.badRequest("INVALID_CSV", "Line " + (i + 1) + ": expected " + CSV_HEADER);
            }
            try {
                long minor = new BigDecimal(c[3].strip()).movePointRight(2).longValueExact();
                out.add(new BankLine(c[1].strip(), c[2].strip().toUpperCase(), minor, c[4].strip().toUpperCase()));
            } catch (ArithmeticException | NumberFormatException e) {
                throw ApiException.badRequest("INVALID_CSV", "Line " + (i + 1) + ": amount must look like 850.00");
            }
        }
        return out;
    }

    public static String toCsv(List<SimulatedBank.Line> lines) {
        StringBuilder sb = new StringBuilder(CSV_HEADER).append('\n');
        for (SimulatedBank.Line l : lines) {
            sb.append(l.valueDate()).append(',').append(l.reference()).append(',').append(l.direction()).append(',')
              .append(BigDecimal.valueOf(l.amount()).movePointLeft(2).toPlainString()).append(',')
              .append(l.currency()).append(',').append(l.description() == null ? "" : l.description().replace(",", " "))
              .append('\n');
        }
        return sb.toString();
    }

    private Run save(UUID merchantId, String source, LocalDate from, LocalDate to, Reconciler.Result r) {
        UUID id = UUID.randomUUID();
        int mism = (int) r.count(Reconciler.Kind.AMOUNT_MISMATCH);
        int missing = (int) r.count(Reconciler.Kind.MISSING_IN_BANK);
        int unexpected = (int) r.count(Reconciler.Kind.UNEXPECTED_IN_BANK);
        String status = r.discrepancies().isEmpty() ? "CLEAN" : "DISCREPANCIES";
        jdbc.update("""
                INSERT INTO reconciliation_runs (id, merchant_id, source, period_from, period_to, matched,
                    amount_mismatches, missing_in_bank, unexpected_in_bank, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, merchantId, source, from, to, r.matched(), mism, missing, unexpected, status);
        for (Discrepancy d : r.discrepancies()) {
            jdbc.update("""
                    INSERT INTO reconciliation_items (run_id, kind, reference, record_type, expected_amount, bank_amount, currency, note)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, d.kind().name(), d.reference(), d.recordType(), d.expectedAmount(), d.bankAmount(), d.currency(), d.note());
        }
        events.record(merchantId, "reconciliation.completed", id, Map.of("runId", id.toString(), "status", status,
                "matched", r.matched(), "discrepancies", r.discrepancies().size()));
        return get(merchantId, id);
    }

    public Run get(UUID merchantId, UUID id) {
        List<Run> runs = jdbc.query("""
                SELECT id, source, period_from, period_to, matched, amount_mismatches, missing_in_bank,
                       unexpected_in_bank, status, created_at
                  FROM reconciliation_runs WHERE id = ? AND merchant_id = ?
                """, (rs, i) -> new Run(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, LocalDate.class),
                rs.getObject(4, LocalDate.class), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getString(9),
                rs.getTimestamp(10).toInstant(), items(rs.getObject(1, UUID.class))), id, merchantId);
        if (runs.isEmpty()) throw ApiException.notFound("Reconciliation");
        return runs.getFirst();
    }

    public List<Run> list(UUID merchantId, int limit) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM reconciliation_runs WHERE merchant_id = ? ORDER BY created_at DESC LIMIT ?",
                UUID.class, merchantId, limit);
        return ids.stream().map(id -> get(merchantId, id)).toList();
    }

    private List<Discrepancy> items(UUID runId) {
        return jdbc.query("""
                SELECT kind, reference, record_type, expected_amount, bank_amount, currency, note
                  FROM reconciliation_items WHERE run_id = ? ORDER BY id
                """, (rs, i) -> new Discrepancy(Reconciler.Kind.valueOf(rs.getString(1)), rs.getString(2), rs.getString(3),
                (Long) rs.getObject(4), (Long) rs.getObject(5), rs.getString(6), rs.getString(7)), runId);
    }

    /** Every night, reconcile yesterday for each merchant that had bank activity. */
    @Scheduled(cron = "0 30 2 * * *", zone = "UTC")
    void nightly() {
        if (!props.jobs().enabled()) return;
        LocalDate yesterday = SimulatedBank.today().minusDays(1);
        for (UUID m : jdbc.queryForList("SELECT DISTINCT merchant_id FROM bank_transactions WHERE value_date = ?", UUID.class, yesterday)) {
            try {
                reconcileWithBankFeed(m, yesterday, yesterday, false, "SCHEDULED");
            } catch (RuntimeException e) {
                log.error("Nightly reconciliation failed for merchant {}", m, e);
            }
        }
    }
}
