package io.kosh.reconciliation;

import io.kosh.reconciliation.Reconciler.BankLine;
import io.kosh.reconciliation.Reconciler.Expected;
import io.kosh.reconciliation.Reconciler.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReconcilerTest {

    @Test
    void classifiesEveryLine() {
        var expected = List.of(
                new Expected("PAY_1", "PAYMENT", "CREDIT", 1000, "INR"),
                new Expected("PAY_2", "PAYMENT", "CREDIT", 2000, "INR"),
                new Expected("KOSH1", "PAYOUT", "DEBIT", 850, "INR"));
        var bank = List.of(
                new BankLine("PAY_1", "CREDIT", 1000, "INR"),     // matched
                new BankLine("KOSH1", "DEBIT", 950, "INR"),       // wrong amount
                new BankLine("NEFT_9", "DEBIT", 500, "INR"));     // unknown
        var r = Reconciler.reconcile(expected, bank);
        assertThat(r.matched()).isEqualTo(1);
        assertThat(r.count(Kind.AMOUNT_MISMATCH)).isEqualTo(1);
        assertThat(r.count(Kind.MISSING_IN_BANK)).isEqualTo(1);     // PAY_2
        assertThat(r.count(Kind.UNEXPECTED_IN_BANK)).isEqualTo(1);  // NEFT_9
    }

    @Test
    void duplicateBankLineIsFlagged() {
        var r = Reconciler.reconcile(List.of(new Expected("PAY_1", "PAYMENT", "CREDIT", 1000, "INR")),
                List.of(new BankLine("PAY_1", "CREDIT", 1000, "INR"), new BankLine("PAY_1", "CREDIT", 1000, "INR")));
        assertThat(r.matched()).isEqualTo(1);
        assertThat(r.count(Kind.UNEXPECTED_IN_BANK)).isEqualTo(1);
    }

    @Test
    void parsesCsvInMajorUnits() {
        var lines = ReconciliationService.parseCsv("""
                date,reference,direction,amount,currency,description
                2026-12-19,PAY_1,credit,1000.50,inr,Card payment
                """);
        assertThat(lines).containsExactly(new BankLine("PAY_1", "CREDIT", 100_050, "INR"));
    }
}
