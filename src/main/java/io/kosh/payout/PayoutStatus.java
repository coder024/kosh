package io.kosh.payout;

/** PROCESSING (sent to the bank) -> PAID or FAILED. A payout fully used for advance repayment is PAID at once. */
public enum PayoutStatus { PROCESSING, PAID, FAILED }
