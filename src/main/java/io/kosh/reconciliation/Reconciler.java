package io.kosh.reconciliation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure matching logic, no database: what Kosh expects the bank to show vs what the bank shows.
 * Matched by reference (every money movement Kosh makes carries one).
 */
public final class Reconciler {

    private Reconciler() {}

    /** Something Kosh recorded that should appear on the bank statement. */
    public record Expected(String reference, String recordType, String direction, long amount, String currency) {}

    /** One line of the bank statement. */
    public record BankLine(String reference, String direction, long amount, String currency) {}

    public enum Kind { AMOUNT_MISMATCH, MISSING_IN_BANK, UNEXPECTED_IN_BANK }

    public record Discrepancy(Kind kind, String reference, String recordType, Long expectedAmount, Long bankAmount,
                              String currency, String note) {}

    public record Result(int matched, List<Discrepancy> discrepancies) {
        public long count(Kind k) {
            return discrepancies.stream().filter(d -> d.kind() == k).count();
        }
    }

    public static Result reconcile(List<Expected> expected, List<BankLine> bank) {
        Map<String, BankLine> byRef = new LinkedHashMap<>();
        List<Discrepancy> out = new ArrayList<>();
        for (BankLine b : bank) {
            if (byRef.putIfAbsent(b.reference(), b) != null) {
                out.add(new Discrepancy(Kind.UNEXPECTED_IN_BANK, b.reference(), null, null, b.amount(), b.currency(),
                        "Duplicate line on the bank statement"));
            }
        }
        int matched = 0;
        for (Expected e : expected) {
            BankLine b = byRef.remove(e.reference());
            if (b == null) {
                out.add(new Discrepancy(Kind.MISSING_IN_BANK, e.reference(), e.recordType(), e.amount(), null, e.currency(),
                        "Kosh recorded this " + e.recordType().toLowerCase() + " but the bank statement doesn't show it"));
            } else if (b.amount() != e.amount() || !b.direction().equals(e.direction()) || !b.currency().equals(e.currency())) {
                out.add(new Discrepancy(Kind.AMOUNT_MISMATCH, e.reference(), e.recordType(), e.amount(), b.amount(), e.currency(),
                        "Bank shows a " + b.direction().toLowerCase() + " of " + io.kosh.common.Money.format(b.amount(), b.currency())
                                + "; Kosh expected a " + e.direction().toLowerCase() + " of " + io.kosh.common.Money.format(e.amount(), e.currency())));
            } else {
                matched++;
            }
        }
        for (BankLine b : byRef.values()) {
            out.add(new Discrepancy(Kind.UNEXPECTED_IN_BANK, b.reference(), null, null, b.amount(), b.currency(),
                    "On the bank statement, but Kosh has no record of it"));
        }
        return new Result(matched, out);
    }
}
