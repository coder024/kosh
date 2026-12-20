package io.kosh.ledger;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerValidationTest {

    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();

    @Test
    void acceptsBalancedEntry() {
        assertThatCode(() -> LedgerService.validate(List.of(
                new PostingLine(a, Direction.DEBIT, 1000, "INR"),
                new PostingLine(b, Direction.CREDIT, 1000, "INR")))).doesNotThrowAnyException();
    }

    @Test
    void rejectsUnbalancedEntry() {
        assertThatThrownBy(() -> LedgerService.validate(List.of(
                new PostingLine(a, Direction.DEBIT, 1000, "INR"),
                new PostingLine(b, Direction.CREDIT, 999, "INR"))))
                .hasMessageContaining("unbalanced");
    }

    @Test
    void rejectsEntryBalancedOnlyAcrossCurrencies() {
        assertThatThrownBy(() -> LedgerService.validate(List.of(
                new PostingLine(a, Direction.DEBIT, 1000, "INR"),
                new PostingLine(b, Direction.CREDIT, 1000, "USD"))))
                .hasMessageContaining("unbalanced");
    }

    @Test
    void rejectsZeroOrNegativeAmounts() {
        assertThatThrownBy(() -> LedgerService.validate(List.of(
                new PostingLine(a, Direction.DEBIT, 0, "INR"),
                new PostingLine(b, Direction.CREDIT, 0, "INR"))))
                .hasMessageContaining("positive");
    }
}
