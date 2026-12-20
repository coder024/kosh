package io.kosh.ledger;

import java.util.UUID;

/** An instruction to the ledger: move this much, in this direction, on this account. */
public record PostingLine(UUID accountId, Direction direction, long amount, String currency) {

    public static PostingLine debit(UUID accountId, long amount, String currency) {
        return new PostingLine(accountId, Direction.DEBIT, amount, currency);
    }

    public static PostingLine credit(UUID accountId, long amount, String currency) {
        return new PostingLine(accountId, Direction.CREDIT, amount, currency);
    }
}
